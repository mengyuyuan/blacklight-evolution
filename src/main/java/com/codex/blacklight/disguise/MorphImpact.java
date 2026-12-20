package com.codex.blacklight.disguise;

import com.codex.blacklight.combat.AnimatedHurtBody;
import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.CreatureAttack;
import com.codex.blacklight.combat.DevastatorCollision;
import com.codex.blacklight.combat.HydraHurtContact;
import com.codex.blacklight.combat.EvolvedVariantPose;
import com.codex.blacklight.combat.HunterContactPose;
import com.codex.blacklight.combat.TerrainImpactEffects;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One server-side action per live body. Replacing the body also discards its contacts. */
final class MorphImpact {
    enum Move {
        LEAP(CreatureAttack.LEAP), SLAM(CreatureAttack.SLAM), SURGE(CreatureAttack.NONE);
        final CreatureAttack attack;
        Move(CreatureAttack attack) { this.attack = attack; }
    }

    static final class Timeline {
        final Move move;
        final long started;
        private final Set<UUID> contacted = new HashSet<>();
        private int age;
        private boolean released;

        Timeline(Move move, long started) {
            this.move = move;
            this.started = started;
        }

        boolean ownsContact(UUID target) { return contacted.add(target); }
        boolean at(int tick) { return age == tick; }
        boolean lunging() {
            return move == Move.LEAP && age > 8 && age < move.attack.windows()[0].from() * 20;
        }
        boolean wrist() {
            return move != Move.SURGE && move.attack.windows()[0].overlaps(age - 1, age);
        }
        boolean ground() { return move == Move.SLAM && !released && age >= 14 && age <= 17; }
        boolean release() {
            if (released) return false;
            released = true;
            return true;
        }
        boolean finished() {
            return switch (move) {
                case LEAP -> age >= move.attack.windows()[0].to() * 20;
                case SLAM -> released || age >= 17;
                case SURGE -> age >= EvolvedVariantPose.SURGE_END;
            };
        }
        boolean advance(long now) {
            if (finished() || now - started != age + 1L) return false;
            ++age;
            return true;
        }
    }

    private Timeline clock;
    final MorphOrgans.Cast organ = new MorphOrgans.Cast();
    private Vec3 previous, look;
    private float charge, power;
    private double speed;

    boolean active() { return clock != null; }
    boolean committed() { return active() && !clock.released; }

    boolean begin(ServerPlayer player, Mob body, Move move, float charge) {
        if (active()) return false;
        if (move == Move.SURGE) {
            if (!(body instanceof BlacklightInfectedHost host) || !host.isEvolved()) return false;
            host.setEvolvedAction(EvolvedVariantPose.SURGE);
        } else if (!(body instanceof BlacklightHunter) && !(body instanceof BlacklightInfectedHost host
                && ("blacklight:blacklight_hunter".equals(host.speciesId()) || "blacklight:hunter".equals(host.speciesId())))) {
            return false;
        }
        this.charge = charge;
        this.speed = 1 + charge * .3;
        float base = move == Move.LEAP ? (float)Math.max(14, player.getAttributeValue(Attributes.ATTACK_DAMAGE) * 1.15) : 24;
        this.power = base * (1 + .65F * charge);
        previous = player.position();
        look = player.getLookAngle().normalize();
        clock = new Timeline(move, player.level().getGameTime());
        return true;
    }

    private void stop(Mob body) {
        if (!clock.finished() && body instanceof BlacklightHunter hunter) hunter.interruptMorphVisual(clock.move.attack);
        if (clock.move == Move.SURGE && body instanceof BlacklightInfectedHost host
                && EvolvedVariantPose.SURGE.equals(host.evolvedAction())) host.setEvolvedAction("");
        clock = null;
    }

    void tick(ServerPlayer player, Mob body, boolean allowed) {
        Timeline t = clock;
        if (t == null) return;
        long now = player.level().getGameTime();
        if (!allowed || !player.isAlive() || previous.distanceToSqr(player.position()) > 64
                || body instanceof BlacklightHunter h && (!h.committedAttack() || h.attackMove() != t.move.attack)
                || t.move == Move.SURGE && !(body instanceof BlacklightInfectedHost host
                    && EvolvedVariantPose.SURGE.equals(host.evolvedAction()))) {
            stop(body);
            return;
        }
        if (now == t.started + t.age) return; // more than one owner sync this tick
        if (!t.advance(now)) { stop(body); return; }
        if (t.move == Move.LEAP && t.at(8)) {
            player.setDeltaMovement(look.x * 1.45 * speed, Math.max(.28, look.y * .70), look.z * 1.45 * speed);
            player.hurtMarked = true;
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, .9F, 1.1F);
        }
        if (t.lunging()) pounce(player, t);
        if (t.wrist()) wrist(player, body, t);
        if (t.ground()) {
            var hit = HunterContactPose.slamGround(player, t.age - 1, t.age, previous, player.position(), body.yBodyRot);
            if (hit != null && MorphContact.clear(player.serverLevel(), player, player.getEyePosition(),
                    hit.getLocation().add(0, .08, 0)) && TerrainImpactEffects.emit(player, hit, 2.4F, true) && t.release()) {
                pulse(player, t, hit.getLocation().add(0, .15, 0));
            }
        } else if (t.move == Move.SURGE && t.at(EvolvedVariantPose.SURGE_CONTACT) && t.release()) {
            pulse(player, t, player.position().add(0, .8, 0));
        }
        previous = player.position();
        if (t.finished()) stop(body);
    }

    // Before the animated wrist swings forward, the hunter can already have crossed
    // a nearby victim. Sweep its leading edge along the observed movement only.
    record Pounce(Vec3 origin, Vec3 forward, Vec3 from, Vec3 to) {
        static final double RADIUS = .525; // half the hunter's 1.05 block width

        static Pounce between(Vec3 old, Vec3 now, Vec3 look) {
            Vec3 travel = now.subtract(old);
            Vec3 heading = new Vec3(look.x, 0, look.z).normalize();
            if (travel.dot(heading) < .04 || travel.lengthSqr() > 6.25) return null;
            Vec3 offset = heading.scale(RADIUS).add(0, .70, 0);
            return new Pounce(old, heading, old.add(offset), now.add(offset));
        }

        boolean ahead(Vec3 point) {
            return point.subtract(origin).dot(forward) >= 0;
        }

        Vec3 contact(AABB bounds) {
            var expanded = bounds.inflate(RADIUS);
            var entry = expanded.contains(from) ? from : expanded.clip(from, to).orElse(null);
            if (entry == null) return null;
            var hit = MorphContact.closest(bounds, entry);
            return ahead(hit) ? hit : null;
        }
    }

    private void pounce(ServerPlayer player, Timeline t) {
        var sweep = Pounce.between(previous, player.position(), look);
        if (sweep == null) return;
        var level = player.serverLevel();
        var eye = player.getEyePosition();
        var region = new AABB(sweep.from(), sweep.to()).inflate(Pounce.RADIUS);
        for (var victim : CombatTargeting.candidates(player, region, e -> !t.contacted.contains(e.getUUID())
                && MorphSkillExecutor.isValidSkillTarget(player, e) && CombatTargeting.damageable(player, e))) {
            if (clock != t || !player.isAlive()) return;
            var body = AnimatedHurtBody.of(victim);
            if (body != null) {
                var skin = DevastatorCollision.skinContact(body, sweep.from(), sweep.to(), Pounce.RADIUS,
                        point -> sweep.ahead(point) && MorphContact.clear(level, player, eye, point));
                if (skin != null) strike(player, t, victim, previous, skin);
                continue;
            }
            for (var box : CombatTargeting.hitboxes(victim)) {
                Vec3 hit = sweep.contact(box);
                if (hit == null || !MorphContact.clear(level, player, eye, hit)) continue;
                strike(player, t, victim, previous);
                break;
            }
        }
    }

    // The first frames of the pounce arc draw the wrist behind the shoulder.
    // A target behind the body must not take the forward strike during that windup.
    static Vec3 forwardContact(HunterContactPose.Sweep sweep, AABB box, Vec3 origin, float yaw) {
        Vec3 hit = sweep.contact(box);
        if (hit == null) return null;
        double angle = Math.toRadians(yaw);
        double ahead = (hit.z - origin.z) * Math.cos(angle) - (hit.x - origin.x) * Math.sin(angle);
        return ahead >= -.05 ? hit : null;
    }

    private void wrist(ServerPlayer player, Mob body, Timeline t) {
        var level = player.serverLevel();
        var move = t.move.attack;
        var region = new AABB(previous, player.position()).inflate(4.5);
        var sweep = new HunterContactPose.Sweep(move, move.windows()[0], t.age - 1, t.age,
                previous, player.position(), body.yBodyRot);
        for (var victim : level.getEntitiesOfClass(LivingEntity.class, region, e -> MorphSkillExecutor.isValidSkillTarget(player, e))) {
            var hit = forwardContact(sweep, victim.getBoundingBox(), player.position(), body.yBodyRot);
            if (hit == null || !MorphContact.clear(level, player, player.getEyePosition(), hit)) continue;
            strike(player, t, victim, player.position());
        }
    }

    private void pulse(ServerPlayer player, Timeline t, Vec3 center) {
        var level = player.serverLevel();
        double radius = 5.5 * (1 + .25 * charge);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 2, .8, .4, .8, 0);
        level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z, 70, 3, 1, 3, .12);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1F, .95F);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, .9F, .75F);
        var region = new AABB(center, center).inflate(radius);
        for (var victim : level.getEntitiesOfClass(LivingEntity.class, region, e -> MorphSkillExecutor.isValidSkillTarget(player, e))) {
            var nearest = MorphContact.closest(victim.getBoundingBox(), center);
            if (center.distanceToSqr(nearest) <= radius * radius && MorphContact.clear(level, player, center, nearest))
                strike(player, t, victim, center);
        }
    }

    private void strike(ServerPlayer player, Timeline t, LivingEntity victim, Vec3 center) {
        strike(player, t, victim, center, null);
    }

    private void strike(ServerPlayer player, Timeline t, LivingEntity victim, Vec3 center, HydraHurtContact.Contact skin) {
        // Reserve before hurt(): the lunge, wrist, callbacks and ground pulse share the same set.
        if (!t.ownsContact(victim.getUUID())) return;
        var source = player.damageSources().playerAttack(player);
        if (!(skin == null ? victim.hurt(source, power) : ((AnimatedHurtBody) victim).hurtAt(source, power, skin))) return;
        if (t.move == Move.LEAP) victim.push(look.x * 1.2 * speed, .45, look.z * 1.2 * speed);
        else {
            Vec3 away = victim.position().subtract(center).normalize();
            victim.push(away.x * 1.1 * speed, .5, away.z * 1.1 * speed);
        }
    }
}
