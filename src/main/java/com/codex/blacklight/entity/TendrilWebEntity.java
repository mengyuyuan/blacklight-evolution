package com.codex.blacklight.entity;

import com.codex.blacklight.combat.BioBombBeat;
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
    private Vec3 contactOrigin;
    private boolean anchorsSampled;
    private List<BioBombAnchor> contacts = List.of();
    private String anchorFrame = "";
    private String contactOffsets = "";
    private String contactTags = "";
    private final List<Entity> linkedProps = new ArrayList<>(2);

    /** Server contacts are authoritative, including removal and the harmless trailing phase. */
    public List<BioBombAnchor> surfaceAnchors() {
        if (level().isClientSide && !strandFrame().equals(anchorFrame)) {
            anchorFrame = strandFrame();
            contacts = BioBombAnchor.decode(anchorFrame,position(),strandOffsets());
        }
        return contacts;
    }

    public int ownerId() {
        return entityData.get(OWNER_ID);
    }

    public long birthTick() {
        String frame=strandFrame();
        int first=frame.lastIndexOf(";@");
        if (first<0) return Long.MIN_VALUE;
        int last=frame.indexOf(':',first+2);
        try { return Long.parseLong(frame,first+2,last<0?frame.length():last,10); }
        catch (NumberFormatException incomplete) { return Long.MIN_VALUE; }
    }

    public boolean wallResidue() {
        return bioBombMode() && (level().isClientSide ? strandFrame().contains(";!R:") : snapped);
    }

    private boolean hasWall() {
        for (var a : contacts) if (a.wall()) return true;
        return false;
    }

    private void setContacts(List<BioBombAnchor> next) {
        contacts = List.copyOf(next);
        contactOrigin = position();
        var packed = new StringBuilder();
        var tags = new StringBuilder();
        for (var contact : contacts) {
            Vec3 rel = contact.point().subtract(position());
            // Static offsets are cached. Preserve the exact contact for partial blocks and fences.
            packed.append(';').append(rel.x).append(',').append(rel.y).append(',').append(rel.z);
            contact.describe(tags,blockPosition());
        }
        if (!bioBombMode() && !contacts.isEmpty()) {
            packed.append(";#").append(contactOrigin.x).append('/').append(contactOrigin.y).append('/').append(contactOrigin.z);
        }
        contactOffsets = packed.toString();
        contactTags = tags.toString();
    }

    private boolean dropInvalidContacts(ServerLevel server) {
        if (contacts.isEmpty() || (tickCount & 1) != 0) return false;
        List<BioBombAnchor> remaining = null;
        for (var contact:contacts) {
            if (contact.intact(server,this)) continue;
            if (remaining==null) remaining = new ArrayList<>(contacts);
            remaining.remove(contact);
        }
        if (remaining==null) return false;
        setContacts(remaining);
        return true;
    }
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

    // A tagged trailing entry extends the existing offset list. Older renderers ignore it.
    // Bind the first offsets to live targets and retain the world timestamp for late observers.
    public String strandFrame() {
        return entityData.get(STRAND_TARGETS);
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
        int anchorId = entityData.get(ANCHOR_ID);
        if (!bioBombMode() && anchorId >= 0) {
            Entity anchor = serverLevel.getEntity(anchorId);
            if (anchor instanceof LivingEntity living && living.isAlive()) {
                setPos(living.getX(), living.getY() + living.getBbHeight() * 0.5, living.getZ());
            }
        }

        ServerPlayer owner = resolveOwner(serverLevel);
        if (owner == null || owner.isSpectator()) {
            discard();
            return;
        }
        double radius = webRadius();
        Vec3 center = position();
        boolean bioBomb = bioBombMode();
        if (!anchorsSampled) {
            anchorsSampled=true;
            setContacts(BioBombAnchor.find(serverLevel,this));
        }
        boolean lostSupport = dropInvalidContacts(serverLevel);
        if (bioBomb && snapped) {
            if (tickCount >= maxLife() + BioBombAnchor.RESIDUE_TICKS || !hasWall()) discard();
            else if (lostSupport) publishStrands(center, List.of(), radius, tier);
            return;
        }
        Vec3 bundleCenter = bioBomb ? center.add(0, BioBombBeat.lift(tickCount, maxLife()), 0) : center;
        List<LivingEntity> victims = findVictims(serverLevel, owner, center, radius);

        if (bioBomb && tickCount == 6) {
            ModWeaponSounds.spatial(owner, "consume.tear", center, .78F, 1.23F);
        }
        if (tickCount == 1 && owner != null && !bioBomb) {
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
                    victim.setDeltaMovement(v.scale(0.28).add(delta.scale(0.22)).add(0.0, 0.09, 0.0));
                    victim.setOnGround(false);
                    victim.hurtMarked = true;
                } else {
                    double activeForce = bioBomb ? pullForce * BioBombBeat.pull(tickCount) : pullForce;
                    Vec3 pull = HellerWeaponRules.computePullVelocity(delta.x, delta.y, delta.z, radius, activeForce);
                    if (pull.lengthSqr() > 1.0E-6) {
                        double lift = (victim.onGround() || victimCenter.y < bundleCenter.y + 0.35)
                                ? (bioBomb ? 0.32 * BioBombBeat.pull(tickCount) : tier >= 2 ? 0.22 : tier == 1 ? 0.16 : 0.11) : 0.0;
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
        linkedProps.clear();
        if (bioBomb && !snapped) {
            AABB looseBox = new AABB(center, center).inflate(radius);
            double rSq = radius * radius;
            for (Entity loose : serverLevel.getEntitiesOfClass(Entity.class, looseBox,
                    e -> e instanceof net.minecraft.world.entity.item.ItemEntity
                            || e instanceof net.minecraft.world.entity.item.FallingBlockEntity)) {
                Vec3 d = bundleCenter.subtract(loose.position());
                double l2 = d.lengthSqr();
                if (l2 > 0.36D && l2 <= rSq && BioBombAnchor.clear(serverLevel,this,loose.getBoundingBox().getCenter())) {
                    if (linkedProps.size()<2) linkedProps.add(loose);
                    if (tickCount<=7) continue;
                    Vec3 pull = d.normalize().scale(0.32D);
                    loose.setDeltaMovement(loose.getDeltaMovement().scale(0.60).add(pull));
                    loose.hurtMarked = true;
                }
            }
        }

        if (lostSupport || tickCount % 2 == 1) {
            publishStrands(center, victims, radius, tier);
        }

        if (!bioBomb && tickCount % 4 == 0) {
            serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z,
                    tier >= 2 ? 16 : 8, radius * 0.25, radius * 0.20, radius * 0.25, 0.04);
        }
        if (tickCount > 1 && (bioBomb ? tickCount == maxLife() - 8 : tickCount % 8 == 0)) {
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
            if (bioBomb && hasWall()) {
                linkedProps.clear();
                publishStrands(center,List.of(),radius,tier);
            } else discard();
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
            if (bioBombMode() && e.getId() == entityData.get(ANCHOR_ID)) continue;
            // Filter before movement, debuffs, strands and hits. A cancelled hit cannot undo a pull.
            if (e.isPassenger() && com.codex.blacklight.combat.ExplicitTarget.mechanical(e.getRootVehicle())
                    || !CombatTargeting.damageable(owner, e) || ConsumeSystem.grappleProtected(e)) continue;
            Vec3 chest = e.position().add(0.0, e.getBbHeight() * (bioBombMode() ? .55 : .5), 0.0);
            if (chest.distanceToSqr(center) <= rSq && BioBombAnchor.clear(level, this, chest)) {
                list.add(e);
            }
        }
        return list;
    }

    private void publishStrands(Vec3 center, List<LivingEntity> victims, double radius, int tier) {
        if (!contacts.isEmpty() && !center.equals(contactOrigin)) setContacts(contacts);
        int cap = switch (tier) { case 0 -> 5; case 1 -> 7; case 2 -> 10; default -> 16; };
        StringBuilder sb = new StringBuilder();
        StringBuilder links = new StringBuilder("@").append(level().getGameTime() - tickCount);
        if (victims.size()>1) victims.sort(java.util.Comparator.comparingInt(Entity::getId));
        int count=0;
        for (LivingEntity v : victims) {
            if (count>=cap) break;
            Vec3 rel=v.position().add(0,v.getBbHeight()*.55,0).subtract(center);
            if (rel.lengthSqr()>(radius+2)*(radius+2)) continue;
            appendVec(sb,rel);
            links.append(':').append(v.getId());
            count++;
        }
        for (Entity prop:linkedProps) {
            if (prop.isRemoved()) continue;
            appendVec(sb, prop.getBoundingBox().getCenter().subtract(center));
            links.append(':').append(prop.getId());
        }
        sb.append(contactOffsets).append(snapped ? ";!R" : ";!A").append(contactTags);
        sb.append(';').append(links);
        entityData.set(STRAND_TARGETS, sb.toString());
    }

    private static void appendVec(StringBuilder sb, Vec3 v) {
        if (!sb.isEmpty()) sb.append(';');
        appendCoordinate(sb,v.x);
        appendCoordinate(sb.append(','),v.y);
        appendCoordinate(sb.append(','),v.z);
    }

    private static void appendCoordinate(StringBuilder sb, double value) {
        long q = Math.round(Math.abs(value)*100.0);
        if (value<0 && q!=0) sb.append('-');
        sb.append(q/100).append('.');
        if (q%100 < 10) sb.append('0');
        sb.append(q%100);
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

        if (bioBombMode()) {
            level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z,
                    24, .49, .41, .49, .19);
        } else {
            if (tier >= 2) {
                level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y, center.z, 3, 0.4, 0.4, 0.4, 0.05);
            }
            level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z,
                    tier >= 2 ? 42 : 20, radius * 0.38, radius * 0.28, radius * 0.38, 0.14);
            level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, center.x, center.y, center.z,
                    tier >= 2 ? 16 : 8, radius * 0.25, 0.6, radius * 0.25, 0.18);
        }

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
