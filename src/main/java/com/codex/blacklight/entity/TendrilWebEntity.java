package com.codex.blacklight.entity;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.combat.ImpactProfile;
import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.PlayerHitEffects;
import com.codex.blacklight.combat.RagdollImpact;
import com.codex.blacklight.combat.WeaponCutContact;
import com.codex.blacklight.combat.WeaponDismemberment;
import com.codex.blacklight.infection.InfectedAttackStyle;
import com.codex.blacklight.item.SymbioteCharm;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.power.HellerWeaponRules;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.ModWeaponSounds;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Prototype 2 Black Hole / Bio-Bomb tendril web entity.
 * Anchors a writhing crimson-obsidian web around a primary victim or detonation center,
 * tethering nearby enemies & solid surfaces and pulling them forcefully inward before snapping.
 */
public final class TendrilWebEntity extends Entity {
    private static final EntityDataAccessor<Integer> OWNER_ID =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ANCHOR_ID =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> BIO_BOMB_MODE =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> MAX_LIFE =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> RADIUS =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> WEB_TIER =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> STRAND_TARGETS =
            SynchedEntityData.defineId(TendrilWebEntity.class, EntityDataSerializers.STRING);

    private float snapDamage = HellerWeaponRules.BLACK_HOLE_SNAP_DAMAGE;
    private double pullForce = HellerWeaponRules.BLACK_HOLE_PULL_FORCE;
    private final List<Vec3> fixedAnchors = new ArrayList<>();
    private boolean anchorsSampled;
    private boolean snapped;

    public TendrilWebEntity(EntityType<? extends TendrilWebEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public static TendrilWebEntity createSnare(ServerLevel level, ServerPlayer owner, LivingEntity victim) {
        return createVictimWeb(level, owner, victim, 0,
                HellerWeaponRules.SNARE_DURATION_TICKS,
                (float) HellerWeaponRules.SNARE_RADIUS,
                HellerWeaponRules.SNARE_SNAP_DAMAGE,
                HellerWeaponRules.SNARE_PULL_FORCE);
    }

    public static TendrilWebEntity createCrossTear(ServerLevel level, ServerPlayer owner, LivingEntity victim) {
        return createVictimWeb(level, owner, victim, 1,
                HellerWeaponRules.CROSS_TEAR_DURATION_TICKS,
                (float) HellerWeaponRules.CROSS_TEAR_RADIUS,
                HellerWeaponRules.CROSS_TEAR_SNAP_DAMAGE,
                HellerWeaponRules.CROSS_TEAR_PULL_FORCE);
    }

    public static TendrilWebEntity createBlackHole(ServerLevel level, ServerPlayer owner, LivingEntity victim) {
        return createVictimWeb(level, owner, victim, 2,
                HellerWeaponRules.BLACK_HOLE_DURATION_TICKS,
                (float) HellerWeaponRules.BLACK_HOLE_RADIUS,
                HellerWeaponRules.BLACK_HOLE_SNAP_DAMAGE,
                HellerWeaponRules.BLACK_HOLE_PULL_FORCE);
    }

    private static TendrilWebEntity createVictimWeb(ServerLevel level, ServerPlayer owner, LivingEntity victim,
                                                    int tier, int life, float radius, float snapDmg, double force) {
        TendrilWebEntity web = new TendrilWebEntity(ModEntities.TENDRIL_WEB.get(), level);
        Vec3 center = victim.position().add(0.0, victim.getBbHeight() * 0.5, 0.0);
        web.setPos(center.x, center.y, center.z);
        web.entityData.set(OWNER_ID, owner != null ? owner.getId() : -1);
        web.entityData.set(ANCHOR_ID, victim.getId());
        web.entityData.set(BIO_BOMB_MODE, false);
        web.entityData.set(WEB_TIER, tier);
        web.entityData.set(MAX_LIFE, life);
        web.entityData.set(RADIUS, radius);
        web.snapDamage = snapDmg;
        web.pullForce = force;
        level.addFreshEntity(web);
        return web;
    }

    public static TendrilWebEntity createBlackHoleAt(ServerLevel level, ServerPlayer owner, Vec3 center) {
        TendrilWebEntity web = new TendrilWebEntity(ModEntities.TENDRIL_WEB.get(), level);
        web.setPos(center.x, center.y, center.z);
        web.entityData.set(OWNER_ID, owner != null ? owner.getId() : -1);
        web.entityData.set(ANCHOR_ID, -1);
        web.entityData.set(BIO_BOMB_MODE, false);
        web.entityData.set(WEB_TIER, 2);
        web.entityData.set(MAX_LIFE, HellerWeaponRules.BLACK_HOLE_DURATION_TICKS);
        web.entityData.set(RADIUS, (float) HellerWeaponRules.BLACK_HOLE_RADIUS);
        web.snapDamage = HellerWeaponRules.BLACK_HOLE_SNAP_DAMAGE;
        web.pullForce = HellerWeaponRules.BLACK_HOLE_PULL_FORCE;
        level.addFreshEntity(web);
        return web;
    }

    public static TendrilWebEntity createBioBomb(ServerLevel level, ServerPlayer owner, Vec3 center, int excludeVictimId) {
        TendrilWebEntity web = new TendrilWebEntity(ModEntities.TENDRIL_WEB.get(), level);
        web.setPos(center.x, center.y, center.z);
        web.entityData.set(OWNER_ID, owner != null ? owner.getId() : -1);
        web.entityData.set(ANCHOR_ID, excludeVictimId);
        web.entityData.set(BIO_BOMB_MODE, true);
        web.entityData.set(WEB_TIER, 3);
        web.entityData.set(MAX_LIFE, HellerWeaponRules.BIO_BOMB_WEB_DURATION_TICKS);
        web.entityData.set(RADIUS, (float) HellerWeaponRules.BIO_BOMB_RADIUS);
        web.snapDamage = HellerWeaponRules.BIO_BOMB_DETONATION_DAMAGE;
        web.pullForce = HellerWeaponRules.BIO_BOMB_PULL_FORCE;
        level.addFreshEntity(web);
        return web;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(OWNER_ID, -1);
        builder.define(ANCHOR_ID, -1);
        builder.define(BIO_BOMB_MODE, false);
        builder.define(WEB_TIER, 2);
        builder.define(MAX_LIFE, HellerWeaponRules.BLACK_HOLE_DURATION_TICKS);
        builder.define(RADIUS, (float) HellerWeaponRules.BLACK_HOLE_RADIUS);
        builder.define(STRAND_TARGETS, "");
    }

    public boolean bioBombMode() {
        return entityData.get(BIO_BOMB_MODE);
    }

    public int webTier() {
        int tier = entityData.get(WEB_TIER);
        if (bioBombMode()) return Math.max(tier, 3);
        return Math.max(0, Math.min(3, tier));
    }

    public int maxLife() {
        return Math.max(1, entityData.get(MAX_LIFE));
    }

    public float webRadius() {
        return Math.max(1.0F, entityData.get(RADIUS));
    }

    public List<Vec3> strandOffsets() {
        String encoded = entityData.get(STRAND_TARGETS);
        if (encoded == null || encoded.isEmpty()) {
            return List.of();
        }
        String[] entries = encoded.split(";");
        List<Vec3> out = new ArrayList<>(entries.length);
        for (String entry : entries) {
            if (entry.isEmpty()) continue;
            String[] coords = entry.split(",");
            if (coords.length != 3) continue;
            try {
                out.add(new Vec3(Double.parseDouble(coords[0]), Double.parseDouble(coords[1]), Double.parseDouble(coords[2])));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            return;
        }
        if (!(level() instanceof ServerLevel serverLevel)) {
            discard();
            return;
        }
        int tier = webTier();
        if (!anchorsSampled) {
            anchorsSampled = true;
            sampleFixedBlockAnchors(serverLevel, tier);
        }

        int anchorId = entityData.get(ANCHOR_ID);
        if (!bioBombMode() && anchorId >= 0) {
            Entity anchor = serverLevel.getEntity(anchorId);
            if (anchor instanceof LivingEntity living && living.isAlive()) {
                setPos(living.getX(), living.getY() + living.getBbHeight() * 0.5, living.getZ());
            }
        }

        ServerPlayer owner = resolveOwner(serverLevel);
        double radius = webRadius();
        Vec3 center = position();
        boolean bioBomb = bioBombMode();
        Vec3 bundleCenter = center;
        List<LivingEntity> victims = findVictims(serverLevel, owner, center, radius);

        if (tickCount == 1 && owner != null) {
            ModWeaponSounds.spatial(owner, "skill.tendril", center, tier >= 2 ? 1.0F : 0.72F, tier >= 2 ? 0.88F : 1.15F);
            ModWeaponSounds.spatial(owner, "consume.tear", center, 0.60F, 1.05F);
        }

        int bunchedCount = 0;
        List<LivingEntity> bunched = bioBomb ? new ArrayList<>() : null;
        for (LivingEntity victim : victims) {
            Vec3 victimCenter = victim.position().add(0.0, victim.getBbHeight() * 0.5, 0.0);
            Vec3 delta = bundleCenter.subtract(victimCenter);
            boolean anchored = CombatTargeting.anchoredBody(victim)
                    || (victim instanceof BlacklightInfectedHost host && host.giantBoss());
            if (!anchored && !ConsumeSystem.grappleProtected(victim)) {
                if (bioBomb && delta.lengthSqr() <= 6.25D) {
                    bunchedCount++;
                    if (bunched != null) bunched.add(victim);
                }
                if (victim.getId() == anchorId && !bioBomb) {
                    Vec3 v = victim.getDeltaMovement();
                    double hoverY = tier >= 2 ? Math.max(0.04, (bundleCenter.y - victimCenter.y) * 0.25) : v.y * 0.5;
                    victim.setDeltaMovement(v.x * 0.32, hoverY, v.z * 0.32);
                    if (tier >= 2) victim.setOnGround(false);
                    victim.hurtMarked = true;
                } else if (bioBomb && tickCount > 7 && delta.lengthSqr() <= 3.24D) {
                    // Suspended WebBundle hover cinch
                    Vec3 v = victim.getDeltaMovement();
                    victim.setDeltaMovement(v.scale(0.28).add(delta.scale(0.14)).add(0.0, 0.04, 0.0));
                    victim.setOnGround(false);
                    victim.hurtMarked = true;
                } else {
                    double activeForce = (bioBomb && tickCount <= 7) ? pullForce * 0.45 : pullForce;
                    Vec3 pull = HellerWeaponRules.computePullVelocity(delta.x, delta.y, delta.z, radius, activeForce);
                    if (pull.lengthSqr() > 1.0E-6) {
                        double lift = (victim.onGround() || victimCenter.y < bundleCenter.y + 0.35)
                                ? (bioBomb ? 0.32 : tier >= 2 ? 0.22 : tier == 1 ? 0.16 : 0.11) : 0.0;
                        Vec3 next = victim.getDeltaMovement().scale(bioBomb ? 0.45 : 0.55).add(pull.x, Math.max(pull.y, lift), pull.z);
                        victim.setDeltaMovement(next);
                        if (lift > 0.05) victim.setOnGround(false);
                        victim.hurtMarked = true;
                    }
                }
            }
            if (tickCount % 8 == 1) {
                victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 22, tier >= 2 ? 3 : 2, false, false));
                float rawDmg = tier == 0 ? 1.5F : HellerWeaponRules.BLACK_HOLE_TICK_DAMAGE;
                float tickDmg = CombatScale.weaponContact(victim,
                        owner != null ? SymbioteCharm.attackBase(owner, rawDmg) : rawDmg);
                var dmgSrc = owner != null ? serverLevel.damageSources().playerAttack(owner) : serverLevel.damageSources().magic();
                victim.hurt(dmgSrc, tickDmg);
                if (owner != null && PlayerHitEffects.fleshBody(victim)) {
                    PlayerHitEffects.emit(owner, victim, InfectedAttackStyle.TEAR, tier >= 2 ? 0.85F : 0.58F, WeaponCutContact.Report.NONE);
                }
            }
        }

        // Prototype 2 tendrilImpact mid-air WebBundle enemy-to-enemy collision crush
        if (bioBomb && tickCount >= 14 && tickCount % 8 == 6 && bunchedCount >= 2 && bunched != null) {
            var dmgSrc = owner != null ? serverLevel.damageSources().playerAttack(owner) : serverLevel.damageSources().magic();
            for (LivingEntity bVictim : bunched) {
                float crushDmg = CombatScale.weaponContact(bVictim,
                        owner != null ? SymbioteCharm.attackBase(owner, HellerWeaponRules.BIO_BOMB_CRUSH_DAMAGE) : HellerWeaponRules.BIO_BOMB_CRUSH_DAMAGE);
                bVictim.hurt(dmgSrc, crushDmg);
                if (owner != null && PlayerHitEffects.fleshBody(bVictim)) {
                    PlayerHitEffects.emit(owner, bVictim, InfectedAttackStyle.TEAR, 1.05F, WeaponCutContact.Report.NONE);
                }
            }
            if (owner != null) {
                ModWeaponSounds.spatial(owner, "consume.crush", bundleCenter, 0.85F, 0.92F);
                PacketDistributor.sendToPlayer(owner, new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.WHIP_SNAP, 0.70F));
            }
        }

        // Pull loose physics props (ItemEntity / FallingBlockEntity) inward without block griefing
        if (bioBomb && tickCount > 7) {
            AABB looseBox = new AABB(center, center).inflate(radius);
            double rSq = radius * radius;
            for (Entity loose : serverLevel.getEntitiesOfClass(Entity.class, looseBox,
                    e -> e instanceof net.minecraft.world.entity.item.ItemEntity
                            || e instanceof net.minecraft.world.entity.item.FallingBlockEntity)) {
                Vec3 d = bundleCenter.subtract(loose.position());
                double l2 = d.lengthSqr();
                if (l2 > 0.36D && l2 <= rSq) {
                    Vec3 pull = d.normalize().scale(0.32D);
                    loose.setDeltaMovement(loose.getDeltaMovement().scale(0.60).add(pull));
                    loose.hurtMarked = true;
                }
            }
        }

        if (tickCount == 1 || tickCount % 2 == 1) {
            publishStrands(center, victims, radius, tier);
        }

        if (tickCount % 4 == 0) {
            serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z,
                    tier >= 2 ? 16 : 8, radius * 0.25, radius * 0.20, radius * 0.25, 0.04);
        }
        if (tickCount > 1 && tickCount % 8 == 0) {
            if (owner != null) {
                ModWeaponSounds.spatial(owner, "consume.tear", center, tier >= 2 ? 0.65F : 0.42F,
                        0.78F + (float) tickCount / maxLife() * 0.42F);
            } else {
                serverLevel.playSound(null, center.x, center.y, center.z, SoundEvents.NETHER_WART_BREAK, SoundSource.PLAYERS,
                        0.45F, 0.72F + (float) tickCount / maxLife() * 0.35F);
            }
        }

        if (tickCount >= maxLife() && !snapped) {
            snapped = true;
            detonateSnap(serverLevel, owner, center, radius, tier, victims);
            discard();
        }
    }

    private ServerPlayer resolveOwner(ServerLevel level) {
        int id = entityData.get(OWNER_ID);
        if (id < 0) return null;
        Entity entity = level.getEntity(id);
        return entity instanceof ServerPlayer sp ? sp : null;
    }

    private List<LivingEntity> findVictims(ServerLevel level, ServerPlayer owner, Vec3 center, double radius) {
        AABB box = new AABB(center, center).inflate(radius + 1.0);
        double rSq = radius * radius;
        List<LivingEntity> list = new ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!e.isAlive() || e.isRemoved() || e.isSpectator()) continue;
            if (owner != null && e == owner) continue;
            if (e instanceof Player p) {
                if (p.isCreative()) continue;
                if (owner != null && !owner.canHarmPlayer(p)) continue;
            }
            if (owner != null && owner.isAlliedTo(e)) continue;
            if (ConsumeSystem.grappleProtected(e)) continue;
            if (e.position().add(0.0, e.getBbHeight() * 0.5, 0.0).distanceToSqr(center) <= rSq) {
                list.add(e);
            }
        }
        return list;
    }

    private void sampleFixedBlockAnchors(ServerLevel level, int tier) {
        Vec3 center = position();
        double r = webRadius() * (tier >= 3 ? 0.92 : 0.88);
        int cap = tier == 0 ? 6 : tier == 1 ? 10 : tier == 2 ? 16 : 24;
        long seed = getUUID().getLeastSignificantBits() ^ getUUID().getMostSignificantBits();

        // Layer 1: Elevated wall/ledge/tree anchors when nearby obstacles exist
        int wallRays = tier >= 3 ? 12 : tier == 2 ? 8 : 6;
        int wallCap = tier >= 3 ? 6 : tier == 2 ? 4 : 2;
        for (int i = 0; i < wallRays && fixedAnchors.size() < wallCap; i++) {
            double j = pseudoHash01(seed, i * 13L + 1L);
            double a = i * (Math.PI * 2.0 / wallRays) + (j - 0.5) * 0.35;
            double dy = 0.05 + 0.36 * pseudoHash01(seed, i * 17L + 3L);
            Vec3 d = new Vec3(Math.cos(a), dy, Math.sin(a)).normalize();
            for (double step = 1.6; step <= r; step += 0.65) {
                Vec3 probe = center.add(d.scale(step));
                BlockPos pos = BlockPos.containing(probe);
                if (!level.isLoaded(pos)) break;
                if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                    fixedAnchors.add(probe.subtract(center));
                    break;
                }
            }
        }

        // Layer 2: Outer low-slung terrain lashes snapping to ground surface
        int outerCount = tier >= 3 ? 10 : tier == 2 ? 8 : tier == 1 ? 6 : 4;
        for (int i = 0; i < outerCount && fixedAnchors.size() < cap; i++) {
            double uA = pseudoHash01(seed, i * 29L + 7L);
            double uR = pseudoHash01(seed, i * 31L + 11L);
            double a = i * (Math.PI * 2.0 / outerCount) + (uA - 0.5) * (Math.PI * 0.85 / outerCount);
            double dist = r * (0.58 + 0.38 * uR);
            double dx = Math.cos(a) * dist;
            double dz = Math.sin(a) * dist;
            double dy = snapToGroundOffset(level, center, dx, dz);
            fixedAnchors.add(new Vec3(dx, dy, dz));
        }

        // Layer 3: Inner ground-gripping anchor roots pinning the core
        int innerCount = tier >= 3 ? 8 : tier == 2 ? 6 : 2;
        for (int i = 0; i < innerCount && fixedAnchors.size() < cap; i++) {
            double uA = pseudoHash01(seed, i * 43L + 19L);
            double uR = pseudoHash01(seed, i * 47L + 23L);
            double a = (i + 0.5) * (Math.PI * 2.0 / innerCount) + (uA - 0.5) * 0.38;
            double dist = 2.0 + 2.6 * uR;
            double dx = Math.cos(a) * dist;
            double dz = Math.sin(a) * dist;
            double dy = snapToGroundOffset(level, center, dx, dz);
            fixedAnchors.add(new Vec3(dx, dy, dz));
        }
    }

    private static double pseudoHash01(long seed, long salt) {
        long x = seed ^ (salt * 0x9E3779B97F4A7C15L);
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        x = x ^ (x >>> 31);
        return ((x >>> 11) & ((1L << 53) - 1)) / (double) (1L << 53);
    }

    private static double snapToGroundOffset(ServerLevel level, Vec3 center, double dx, double dz) {
        double wx = center.x + dx;
        double wz = center.z + dz;
        int topY = (int) Math.floor(center.y + 2.5D);
        int botY = (int) Math.floor(center.y - 4.5D);
        for (int y = topY; y >= botY; y--) {
            BlockPos pos = BlockPos.containing(wx, y, wz);
            if (!level.isLoaded(pos)) break;
            var shape = level.getBlockState(pos).getCollisionShape(level, pos);
            if (!shape.isEmpty()) {
                double surfY = pos.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                return (surfY + 0.05D) - center.y;
            }
        }
        return -0.88D;
    }

    private void publishStrands(Vec3 center, List<LivingEntity> victims, double radius, int tier) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        int maxTotal = tier >= 3 ? 36 : tier == 2 ? 26 : tier == 1 ? 14 : 9;
        int victimCap = tier >= 3 ? 16 : 10;
        for (LivingEntity v : victims) {
            if (count >= victimCap || count >= maxTotal) break;
            Vec3 rel = v.position().add(0.0, v.getBbHeight() * 0.55, 0.0).subtract(center);
            if (rel.lengthSqr() > 0.12 && rel.lengthSqr() <= (radius + 2.0) * (radius + 2.0)) {
                appendVec(sb, rel);
                count++;
            }
        }
        for (Vec3 anchor : fixedAnchors) {
            if (count >= maxTotal) break;
            appendVec(sb, anchor);
            count++;
        }
        entityData.set(STRAND_TARGETS, sb.toString());
    }

    private static void appendVec(StringBuilder sb, Vec3 v) {
        if (!sb.isEmpty()) sb.append(';');
        sb.append(String.format(Locale.ROOT, "%.2f,%.2f,%.2f", v.x, v.y, v.z));
    }

    private void detonateSnap(ServerLevel level, ServerPlayer owner, Vec3 center, double radius, int tier, List<LivingEntity> victims) {
        var dmgSrc = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().magic();
        for (LivingEntity victim : victims) {
            float base = owner != null ? SymbioteCharm.attackBase(owner, snapDamage) : snapDamage;
            float finalDamage = CombatScale.weaponContact(victim, base);
            victim.hurt(dmgSrc, finalDamage);

            if (victim.isDeadOrDying() && RagdollImpact.supportedBody(victim)) {
                victim.setData(ModAttachments.DISMEMBER, victim.getData(ModAttachments.DISMEMBER) | WeaponDismemberment.MESH_CUT);
            }
            if (owner != null && PlayerHitEffects.fleshBody(victim)) {
                PlayerHitEffects.emit(owner, victim, InfectedAttackStyle.BURST, tier >= 3 ? 1.65F : tier == 2 ? 1.38F : 0.92F, WeaponCutContact.Report.NONE);
            }

            boolean boss = CombatTargeting.anchoredBody(victim)
                    || (victim instanceof BlacklightInfectedHost host && host.giantBoss());
            if (!boss && !ConsumeSystem.grappleProtected(victim)) {
                Vec3 out = victim.position().subtract(center);
                Vec3 flat = new Vec3(out.x, 0.0, out.z);
                Vec3 pushDir = flat.lengthSqr() > 1.0E-4 ? flat.normalize() : new Vec3(0, 0, 1);
                float yaw = (float) Math.toDegrees(Math.atan2(-pushDir.x, pushDir.z));
                if (tier == 0) {
                    ImpactControl.begin(victim, new ImpactProfile(HitReaction.HEAVY, ImpactProfile.BODY, 16, 0.45, 0.16, false), yaw);
                    victim.setDeltaMovement(pushDir.scale(0.35).add(0.0, 0.18, 0.0));
                } else {
                    ImpactControl.begin(victim, new ImpactProfile(HitReaction.HEAVY, ImpactProfile.FALL, 28, 0.90, 0.36, true), yaw);
                    victim.setDeltaMovement(pushDir.scale(bioBombMode() ? 1.25 : 0.72).add(0.0, bioBombMode() ? 0.55 : 0.44, 0.0));
                }
                victim.hurtMarked = true;
            }
        }

        if (tier >= 2) {
            level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y, center.z, 3, 0.4, 0.4, 0.4, 0.05);
        }
        level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z,
                bioBombMode() ? 80 : tier >= 2 ? 42 : 20, radius * 0.38, radius * 0.28, radius * 0.38, 0.14);
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, center.x, center.y, center.z,
                bioBombMode() ? 30 : tier >= 2 ? 16 : 8, radius * 0.25, 0.6, radius * 0.25, 0.18);

        if (owner != null) {
            ModWeaponSounds.spatial(owner, "skill.tendril", center, tier >= 2 ? 1.0F : 0.75F, tier >= 3 ? 0.68F : 0.82F);
            ModWeaponSounds.spatial(owner, "consume.crush", center, tier >= 2 ? 0.85F : 0.55F, 0.85F);
            PacketDistributor.sendToPlayer(owner, new PhysicalFeedbackPayload(
                    tier >= 2 ? PhysicalFeedbackPayload.Effect.CLAW_HEAVY : PhysicalFeedbackPayload.Effect.WHIP_SNAP,
                    tier >= 3 ? 1.45F : tier == 2 ? 0.98F : 0.62F));
        } else {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.PLAYERS, 0.85F, 0.62F);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("MaxLife")) entityData.set(MAX_LIFE, tag.getInt("MaxLife"));
        if (tag.contains("Radius")) entityData.set(RADIUS, tag.getFloat("Radius"));
        if (tag.contains("BioBomb")) entityData.set(BIO_BOMB_MODE, tag.getBoolean("BioBomb"));
        if (tag.contains("WebTier")) entityData.set(WEB_TIER, tag.getInt("WebTier"));
        if (tag.contains("SnapDamage")) snapDamage = tag.getFloat("SnapDamage");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("MaxLife", maxLife());
        tag.putFloat("Radius", webRadius());
        tag.putBoolean("BioBomb", bioBombMode());
        tag.putInt("WebTier", webTier());
        tag.putFloat("SnapDamage", snapDamage);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
