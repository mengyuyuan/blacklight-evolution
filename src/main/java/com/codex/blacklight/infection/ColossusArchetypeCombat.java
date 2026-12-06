package com.codex.blacklight.infection;

import com.codex.blacklight.combat.ConsumeSequence;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.*;

/** Distinct high-tier Boss combat movesets for Seraph, Kaiju, and Abyssal apex archetypes. */
public final class ColossusArchetypeCombat {
    public enum Move {
        NONE,
        SERAPH_LANCE_VOLLEY,
        SERAPH_DIVE_SLASH,
        KAIJU_ATOMIC_BREATH,
        KAIJU_TAIL_QUAKE,
        ABYSSAL_TENDRIL_PULL,
        ABYSSAL_SPORE_FIELD
    }

    private static final class State {
        Move active = Move.NONE;
        int elapsed = 0;
        int rangedCooldown = 40;
        int closeCooldown = 30;
        Vec3 aim = new Vec3(0, 0, 1);
        UUID lockedTarget = null;
    }

    private static final Map<Mob, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private ColossusArchetypeCombat() {}

    public static int hostPlan(Mob mob) {
        if (mob == null) return 0;
        if (ConsumeSequence.humanoid(mob)) return 0;
        boolean ground = !(mob instanceof WaterAnimal || mob instanceof FlyingMob || mob instanceof FlyingAnimal);
        if (ConsumeSequence.quadruped(mob) || !ground) return 1;
        float width = mob.getBbWidth(), height = mob.getBbHeight();
        return width > height * 1.3F ? 2 : height > width * 1.8F ? 0 : 1;
    }

    public static Move selectMove(int archetype, double dist, double width, boolean rangedReady, boolean closeReady) {
        if (!Double.isFinite(dist) || dist < 0) return Move.NONE;
        double w = Math.max(1.0, width);
        if (archetype == TissueChimera.ARCHETYPE_SERAPH) {
            if (dist >= 6.0 && dist <= 48.0 && rangedReady) return Move.SERAPH_LANCE_VOLLEY;
            if (dist >= 9.0 && dist <= 32.0 && closeReady) return Move.SERAPH_DIVE_SLASH;
        } else if (archetype == TissueChimera.ARCHETYPE_KAIJU) {
            if (dist <= Math.max(6.5, w * 1.45) && closeReady) return Move.KAIJU_TAIL_QUAKE;
            if (dist >= 4.0 && dist <= 44.0 && rangedReady) return Move.KAIJU_ATOMIC_BREATH;
        } else if (archetype == TissueChimera.ARCHETYPE_ABYSSAL) {
            if (dist >= 7.0 && dist <= 34.0 && rangedReady) return Move.ABYSSAL_TENDRIL_PULL;
            if (dist <= Math.max(9.0, w * 1.65) && closeReady) return Move.ABYSSAL_SPORE_FIELD;
        }
        return Move.NONE;
    }

    public static float scaledDamage(double baseAttack, float bodyScale, float factor) {
        double atk = Double.isFinite(baseAttack) ? Math.max(4.0, baseAttack) : 6.0;
        double sc = Float.isFinite(bodyScale) ? Math.max(1.0F, bodyScale) : 1.0F;
        float f = Float.isFinite(factor) ? Math.max(0.1F, factor) : 1.0F;
        return (float) Math.min(180.0, atk * (1.0 + 0.22 * Math.log1p(sc - 1.0)) * f);
    }

    public static void forget(Mob mob) {
        if (mob != null) STATES.remove(mob);
    }

    private static DustParticleOptions dust(int rgb, float size) {
        float r = ((rgb >> 16) & 0xFF) / 255F;
        float g = ((rgb >> 8) & 0xFF) / 255F;
        float b = (rgb & 0xFF) / 255F;
        return new DustParticleOptions(new Vector3f(r, g, b), size);
    }

    public static void tick(Mob mob, ServerLevel level, int hostPlan, TissueInheritance genes, String speciesId,
                            float bodyScale, LivingEntity target) {
        if (mob == null || level == null || !mob.isAlive() || mob.isNoAi()
                || level.getDifficulty() == Difficulty.PEACEFUL
                || genes == null || TissueChimera.apexTier(genes) < 1) {
            return;
        }
        State s = STATES.computeIfAbsent(mob, k -> new State());
        if (s.rangedCooldown > 0) s.rangedCooldown--;
        if (s.closeCooldown > 0) s.closeCooldown--;

        int arch = TissueChimera.apexArchetype(hostPlan, genes);
        var palette = TissueChimera.apexPalette(arch, speciesId, mob.getUUID().getLeastSignificantBits());

        if (s.active == Move.NONE) {
            if (target == null || !NativeInfectionCombat.validTarget(mob, target) || !mob.hasLineOfSight(target)) return;
            double dist = mob.distanceTo(target);
            Move next = selectMove(arch, dist, mob.getBbWidth(), s.rangedCooldown == 0, s.closeCooldown == 0);
            if (next == Move.NONE) return;
            s.active = next;
            s.elapsed = 0;
            s.lockedTarget = target.getUUID();
            Vec3 origin = mob.getEyePosition();
            Vec3 dir = target.getBoundingBox().getCenter().subtract(origin);
            s.aim = dir.lengthSqr() > 0.001 ? dir.normalize() : mob.getLookAngle().normalize();
        }

        LivingEntity currentTarget = target;
        if (currentTarget == null && s.lockedTarget != null && level.getEntity(s.lockedTarget) instanceof LivingEntity le && le.isAlive()) {
            currentTarget = le;
        }
        if (currentTarget != null && currentTarget.isAlive()) {
            mob.getLookControl().setLookAt(currentTarget, 30, 30);
        }

        double baseAtk = mob.getAttribute(Attributes.ATTACK_DAMAGE) != null ? mob.getAttributeValue(Attributes.ATTACK_DAMAGE) : 8.0;
        switch (s.active) {
            case SERAPH_LANCE_VOLLEY -> tickSeraphVolley(mob, level, s, currentTarget, baseAtk, bodyScale, palette);
            case SERAPH_DIVE_SLASH -> tickSeraphDive(mob, level, s, currentTarget, baseAtk, bodyScale, palette);
            case KAIJU_ATOMIC_BREATH -> tickKaijuBreath(mob, level, s, currentTarget, baseAtk, bodyScale, palette);
            case KAIJU_TAIL_QUAKE -> tickKaijuQuake(mob, level, s, baseAtk, bodyScale, palette);
            case ABYSSAL_TENDRIL_PULL -> tickAbyssalPull(mob, level, s, currentTarget, baseAtk, bodyScale, palette);
            case ABYSSAL_SPORE_FIELD -> tickAbyssalSpore(mob, level, s, baseAtk, bodyScale, palette);
            case NONE -> {}
        }
    }

    private static void tickSeraphVolley(Mob mob, ServerLevel level, State s, LivingEntity target, double baseAtk, float bodyScale, TissueChimera.Palette p) {
        int t = s.elapsed++;
        if (t == 2 || t == 7 || t == 12 || t == 17) {
            Vec3 from = mob.getEyePosition().add(0, mob.getBbHeight() * 0.15, 0);
            Vec3 dir = target != null && target.isAlive() ? target.getBoundingBox().getCenter().subtract(from) : s.aim;
            if (dir.lengthSqr() < 0.001) dir = mob.getLookAngle();
            dir = dir.normalize();
            double range = Math.min(48.0, 20.0 + bodyScale * 1.5);
            var beamDust = dust(p.coreRgb(), 1.6F);
            for (int step = 1; step <= 20; step++) {
                Vec3 pt = from.add(dir.scale(range * (step / 20.0)));
                level.sendParticles(beamDust, pt.x, pt.y, pt.z, 2, 0.08, 0.08, 0.08, 0.0);
            }
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.DROWNED_SHOOT, SoundSource.HOSTILE, 1.5F, 1.15F);
            float dmg = scaledDamage(baseAtk, bodyScale, 0.55F);
            damageAlongRay(mob, level, from, dir, range, 2.1, dmg, false);
        }
        if (t >= 20) { s.active = Move.NONE; s.rangedCooldown = 110; }
    }

    private static void tickSeraphDive(Mob mob, ServerLevel level, State s, LivingEntity target, double baseAtk, float bodyScale, TissueChimera.Palette p) {
        int t = s.elapsed++;
        if (t == 0) {
            Vec3 to = target != null ? target.position().subtract(mob.position()) : mob.getLookAngle().scale(12);
            Vec3 horiz = new Vec3(to.x, 0, to.z);
            Vec3 impulse = horiz.lengthSqr() > 0.01 ? horiz.normalize().scale(1.15) : Vec3.ZERO;
            mob.setDeltaMovement(impulse.x, 0.72, impulse.z);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WITHER_SHOOT, SoundSource.HOSTILE, 1.4F, 0.9F);
        }
        if (t % 3 == 0) {
            level.sendParticles(dust(p.veinRgb(), 1.5F), mob.getX(), mob.getY() + mob.getBbHeight() * 0.4, mob.getZ(), 8, 0.6, 0.4, 0.6, 0.05);
        }
        if (t == 14) {
            double rad = Math.min(12.0, Math.max(5.5, mob.getBbWidth() * 1.4));
            float dmg = scaledDamage(baseAtk, bodyScale, 1.15F);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.8F, 0.65F);
            level.sendParticles(dust(p.coreRgb(), 2.0F), mob.getX(), mob.getY() + 0.5, mob.getZ(), 26, rad * 0.45, 0.4, rad * 0.45, 0.12);
            for (var hit : level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(rad), e -> NativeInfectionCombat.validTarget(mob, e))) {
                strike(mob, hit, dmg);
                hit.push(hit.getX() - mob.getX(), 0.4, hit.getZ() - mob.getZ());
            }
        }
        if (t >= 22) { s.active = Move.NONE; s.closeCooldown = 120; }
    }

    private static void tickKaijuBreath(Mob mob, ServerLevel level, State s, LivingEntity target, double baseAtk, float bodyScale, TissueChimera.Palette p) {
        int t = s.elapsed++;
        mob.getNavigation().stop();
        Vec3 mouth = mob.getEyePosition().add(0, mob.getBbHeight() * 0.08, 0);
        if (t < 24) {
            if (target != null && target.isAlive()) {
                Vec3 desired = target.getBoundingBox().getCenter().subtract(mouth);
                if (desired.lengthSqr() > 0.001) s.aim = s.aim.lerp(desired.normalize(), 0.18).normalize();
            }
            if (t == 0) level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 2.4F, 0.5F);
            if (t == 6) level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE, 2.0F, 0.7F);
            if (t % 2 == 0) {
                level.sendParticles(dust(p.coreRgb(), 2.1F), mouth.x, mouth.y, mouth.z, 10, mob.getBbWidth() * 0.25, 0.4, mob.getBbWidth() * 0.25, 0.04);
                level.sendParticles(dust(p.veinRgb(), 1.8F), mob.getX(), mob.getY() + mob.getBbHeight() * 0.65, mob.getZ(), 10, mob.getBbWidth() * 0.35, 0.6, mob.getBbWidth() * 0.35, 0.02);
            }
        } else {
            if (t == 24) {
                level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 2.4F, 0.65F);
            }
            if (target != null && target.isAlive()) {
                Vec3 desired = target.getBoundingBox().getCenter().subtract(mouth);
                if (desired.lengthSqr() > 0.001) s.aim = s.aim.lerp(desired.normalize(), 0.04).normalize();
            }
            double range = Math.min(44.0, 16.0 + bodyScale * 2.2);
            boolean cyan = (p.veinRgb() & 0xFF) > 0xA0;
            if (t % 2 == 0) {
                var coreDust = dust(p.coreRgb(), 2.4F);
                for (int step = 1; step <= 26; step++) {
                    Vec3 pt = mouth.add(s.aim.scale(range * (step / 26.0)));
                    level.sendParticles(coreDust, pt.x, pt.y, pt.z, 2, 0.16, 0.16, 0.16, 0.01);
                    if (step % 2 == 0) {
                        level.sendParticles(cyan ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME, pt.x, pt.y, pt.z, 1, 0.15, 0.15, 0.15, 0.02);
                    }
                }
            }
            if (t % 5 == 0) {
                float dmg = scaledDamage(baseAtk, bodyScale, 0.65F);
                damageAlongRay(mob, level, mouth, s.aim, range, Math.min(3.5, 1.6 + bodyScale * 0.12), dmg, true);
            }
        }
        if (t >= 54) { s.active = Move.NONE; s.rangedCooldown = 140; }
    }

    private static void tickKaijuQuake(Mob mob, ServerLevel level, State s, double baseAtk, float bodyScale, TissueChimera.Palette p) {
        int t = s.elapsed++;
        mob.getNavigation().stop();
        if (t == 0) level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.8F, 0.45F);
        if (t == 8) {
            double rad = Math.min(16.0, Math.max(6.5, mob.getBbWidth() * 1.6));
            float dmg = scaledDamage(baseAtk, bodyScale, 1.25F);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.HOSTILE, 2.2F, 0.5F);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, mob.getX(), mob.getY() + 0.3, mob.getZ(), 28, rad * 0.45, 0.3, rad * 0.45, 0.08);
            level.sendParticles(dust(p.coreRgb(), 2.2F), mob.getX(), mob.getY() + 0.4, mob.getZ(), 28, rad * 0.45, 0.4, rad * 0.45, 0.1);
            for (var hit : level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(rad), e -> NativeInfectionCombat.validTarget(mob, e))) {
                strike(mob, hit, dmg);
                Vec3 away = hit.position().subtract(mob.position());
                Vec3 dir = away.horizontalDistanceSqr() > 0.01 ? new Vec3(away.x, 0, away.z).normalize() : new Vec3(1, 0, 0);
                hit.setDeltaMovement(hit.getDeltaMovement().add(dir.x * 0.9, 0.65, dir.z * 0.9));
            }
        }
        if (t >= 14) { s.active = Move.NONE; s.closeCooldown = 110; }
    }

    private static void tickAbyssalPull(Mob mob, ServerLevel level, State s, LivingEntity target, double baseAtk, float bodyScale, TissueChimera.Palette p) {
        int t = s.elapsed++;
        if (t == 0 && target != null && target.isAlive()) {
            Vec3 from = mob.getBoundingBox().getCenter();
            Vec3 to = target.getBoundingBox().getCenter();
            var lash = dust(p.coreRgb(), 1.7F);
            for (int i = 1; i <= 18; i++) {
                Vec3 pt = from.lerp(to, i / 18.0);
                level.sendParticles(lash, pt.x, pt.y, pt.z, 2, 0.12, 0.12, 0.12, 0.01);
            }
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.HOSTILE, 1.6F, 0.45F);
            Vec3 pull = from.subtract(to);
            if (pull.lengthSqr() > 0.25) {
                Vec3 dir = pull.normalize();
                target.setDeltaMovement(dir.x * 1.45, Math.max(0.35, dir.y * 0.8 + 0.25), dir.z * 1.45);
            }
            strike(mob, target, scaledDamage(baseAtk, bodyScale, 0.85F));
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 1), mob);
        }
        if (t >= 14) { s.active = Move.NONE; s.rangedCooldown = 100; }
    }

    private static void tickAbyssalSpore(Mob mob, ServerLevel level, State s, double baseAtk, float bodyScale, TissueChimera.Palette p) {
        int t = s.elapsed++;
        double rad = Math.min(12.0, Math.max(6.0, mob.getBbWidth() * 1.5));
        if (t == 0) {
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.SCULK_CATALYST_BLOOM, SoundSource.HOSTILE, 2.0F, 0.55F);
        }
        if (t % 4 == 0) {
            level.sendParticles(dust(p.veinRgb(), 2.2F), mob.getX(), mob.getY() + mob.getBbHeight() * 0.35, mob.getZ(), 18, rad * 0.5, mob.getBbHeight() * 0.25, rad * 0.5, 0.04);
            level.sendParticles(ParticleTypes.DRAGON_BREATH, mob.getX(), mob.getY() + 0.4, mob.getZ(), 10, rad * 0.45, 0.4, rad * 0.45, 0.02);
        }
        if (t % 10 == 0) {
            float dmg = scaledDamage(baseAtk, bodyScale, 0.42F);
            for (var hit : level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(rad), e -> NativeInfectionCombat.validTarget(mob, e))) {
                strike(mob, hit, dmg);
                hit.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 1), mob);
            }
        }
        if (t >= 40) { s.active = Move.NONE; s.closeCooldown = 120; }
    }

    private static void strike(Mob mob, LivingEntity hit, float dmg) {
        var source = TissueAttackSource.mobAttack(mob);
        hit.hurt(source, dmg);
        int stage = com.codex.blacklight.apex.ApexVirusEngine.effectiveStage(mob);
        if (stage >= 4 && hit.isAlive()) {
            com.codex.blacklight.apex.ApexNecrosisHandler.applyHit(hit, mob, source, stage, dmg);
        }
    }

    private static void damageAlongRay(Mob mob, ServerLevel level, Vec3 from, Vec3 dir, double range, double radius, float dmg, boolean ignite) {
        Vec3 end = from.add(dir.scale(range));
        AABB box = new AABB(from, end).inflate(radius);
        for (var hit : level.getEntitiesOfClass(LivingEntity.class, box, e -> NativeInfectionCombat.validTarget(mob, e))) {
            Vec3 rel = hit.getBoundingBox().getCenter().subtract(from);
            double along = rel.dot(dir);
            if (along < -1.0 || along > range + 1.0) continue;
            Vec3 closest = from.add(dir.scale(Math.max(0.0, Math.min(range, along))));
            double perpSq = hit.getBoundingBox().getCenter().distanceToSqr(closest);
            double hitRad = radius + hit.getBbWidth() * 0.5;
            if (perpSq <= hitRad * hitRad) {
                strike(mob, hit, dmg);
                if (ignite) hit.igniteForSeconds(3.0F);
            }
        }
    }
}
