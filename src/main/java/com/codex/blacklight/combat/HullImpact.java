package com.codex.blacklight.combat;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.function.BooleanSupplier;

/** A weapon can hit several hull parts. Permission, damage and feedback belong
 * to the chassis, once in the move's contact window. */
public enum HullImpact {
    FIST(.78F, 1.03F), CLAWS(.91F, 1.42F), HAMMER(1.38F, .62F), WHIP(.98F, 1.23F),
    MUSCLE(1.16F, .77F), BLADE(1.09F, 1.13F), TENDRILS(1.02F, .87F), BLAST(1.44F, .58F);

    private static final HullImpact[] IDS = values();
    private final float weight, pitch;

    HullImpact(float weight, float pitch) {
        this.weight = weight;
        this.pitch = pitch;
    }

    public static HullImpact byId(int id) {
        return id >= 0 && id < IDS.length ? IDS[id] : FIST;
    }

    static HullImpact of(PowerForm form) {
        return switch (form) {
            case CLAWS -> CLAWS;
            case HAMMERFISTS -> HAMMER;
            case WHIPFIST -> WHIP;
            case MUSCLE_MASS -> MUSCLE;
            case BLADE -> BLADE;
            case TENDRILS -> TENDRILS;
            default -> FIST;
        };
    }

    public static boolean brace(WeaponMove move) {
        if (move == null) return false;
        return switch (move.uncharged()) {
            case HAMMER_JAB, HAMMER_HOOK, HAMMER_COMBO_C, HAMMER_COMBO_D -> true;
            default -> false;
        };
    }

    static int hold(PowerForm form, ImpactTier tier, int beat, boolean charged) {
        // A metal catch should not eat the next link of a fast claw combo.
        int limit = form == PowerForm.HAMMERFISTS ? 5 : form == PowerForm.WHIPFIST || form == PowerForm.CLAWS ? 2 : 4;
        return Math.min(limit, CombatCadence.actorHold(form, tier, beat, charged, false, false));
    }

    /** Swept overlaps often report an interior point. Move the decal to the
     * first plate on that same sightline, without extending the attack. */
    static Vec3 surface(List<HydraContact.Box> skin, Vec3 point, Vec3 eye) {
        double best = eye.distanceToSqr(point);
        Vec3 contact = point;
        for (var box : skin) {
            if (box.contains(eye)) continue;
            Vec3 entry = box.clip(eye, point).orElse(null);
            if (entry != null && eye.distanceToSqr(entry) < best) {
                best = eye.distanceToSqr(entry);
                contact = entry;
            }
        }
        return contact;
    }

    static Vec3 normal(List<HydraContact.Box> skin, Vec3 point, Vec3 from) {
        var towards = from.subtract(point).normalize();
        double nearest = Double.POSITIVE_INFINITY;
        Vec3 normal = towards;
        for (var box : skin) {
            double d = box.nearest(point).distanceToSqr(point);
            if (d > nearest + 1e-6) continue;
            Vec3 face = box.surfaceNormal(point, towards);
            if (d + 1e-6 < nearest || face.dot(towards) > normal.dot(towards)) {
                nearest = d;
                normal = face;
            }
        }
        return normal.lengthSqr() < .9 ? new Vec3(0, 1, 0) : normal;
    }

    boolean strike(ServerPlayer player, Entity hull, float damage, Vec3 point, List<HydraContact.Box> skin,
                   float charge, boolean first, BooleanSupplier current) {
        return strike(player,hull,damage,point,skin,charge,first,current,Vec3.ZERO);
    }

    boolean strike(ServerPlayer player, Entity hull, float damage, Vec3 point, List<HydraContact.Box> skin,
                   float charge, boolean first, BooleanSupplier current, Vec3 travel) {
        var level = player.serverLevel();
        if (point == null || !Double.isFinite(point.lengthSqr()) || !Float.isFinite(damage) || damage <= 0
                || !current.getAsBoolean() || !ExplicitTarget.mechanical(hull)
                || !VehicleDamageBridge.valid(player, level) || player.isSpectator()
                || !ExplicitTarget.selectable(player, hull) || !level.mayInteract(player, hull.blockPosition())
                || !VehicleDamageBridge.loaded(level, player.getEyePosition(), point)
                || !CombatTargeting.clearRay(player, player.getEyePosition(), point)) return false;
        var before = player.position();
        var chassis = hull.position();
        float yaw = hull.getYRot(), pitch = hull.getXRot();
        float bank = hull instanceof BlackwatchHelicopter craft ? craft.bank() : 0;
        float turret = hull instanceof MilitaryVehicle vehicle ? vehicle.turretYaw() : 0;
        float gun = hull instanceof MilitaryVehicle vehicle ? vehicle.gunPitch() : 0;
        if (!VehicleDamageBridge.allowWeaponEvent(player, hull) || !current.getAsBoolean()
                || !VehicleDamageBridge.valid(player, level) || player.isSpectator()
                || !before.equals(player.position()) || !chassis.equals(hull.position())
                || hull.getYRot() != yaw || hull.getXRot() != pitch
                || hull instanceof BlackwatchHelicopter craft && craft.bank() != bank
                || hull instanceof MilitaryVehicle v && (v.turretYaw() != turret || v.gunPitch() != gun)
                || !ExplicitTarget.selectable(player, hull) || !level.mayInteract(player, hull.blockPosition())
                || !VehicleDamageBridge.loaded(level, player.getEyePosition(), point)
                || !CombatTargeting.clearRay(player, player.getEyePosition(), point)) return false;
        point = surface(skin, point, player.getEyePosition());
        Vec3 n = normal(skin, point, player.getEyePosition());
        var source = player.damageSources().playerAttack(player);
        float amount = this == BLAST ? damage : damage * VehicleDamageBridge.prototypeScale(player);
        float impulse = weight * (.84F + Math.min(.34F, damage / 72F) + Math.min(.32F, .32F * charge));
        // The existing cosmetic token also identifies the striker to observers.
        // Restrict retargeting to the actor who actually received this contact.
        long token = PlateImpact.token(player.getId(),level.random.nextInt(),travel,n);
        var strike = new PlateImpact(this, token, impulse);
        boolean accepted;
        if (hull instanceof MilitaryVehicle v) {
            float armor = this == BLAST ? 1F : VehicleDamageBridge.meleeMultiplier(v);
            accepted = v.hurtAt(source, amount * armor, point, point.subtract(player.getEyePosition()),
                    VehicleFeedbackMotion.Impact.WEAPON, strike);
        } else if (hull instanceof BlackwatchHelicopter craft) {
            accepted = craft.hurtAt(source, amount, point, strike);
        } else {
            accepted = ExternalHull.hurt(player, hull, source, damage, amount);
        }
        if (!accepted) return false;
        float size = strike.force();
        var event = new GunplayFeedbackPayload(hull.getId(), ordinal(), GunplayFeedbackPayload.HULL_STRIKE, 3,
                point.x, point.y, point.z, chassis.x, chassis.y, chassis.z, (float)n.x, (float)n.y, (float)n.z,
                size, strike.token());
        if (event.valid()) PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, 80, event);
        var cue = switch (this) {
            case CLAWS, TENDRILS -> SoundEvents.CHAIN_BREAK;
            case WHIP -> SoundEvents.TRIDENT_HIT_GROUND;
            case HAMMER, BLAST -> SoundEvents.ANVIL_LAND;
            case BLADE -> SoundEvents.ANVIL_HIT;
            case MUSCLE, FIST -> SoundEvents.IRON_GOLEM_HURT;
        };
        float volume = Math.min(1.28F, size) * (first ? .94F : .36F);
        level.playSound(null, point.x, point.y, point.z, cue, SoundSource.PLAYERS, volume, this.pitch);
        if (first) level.playSound(null, point.x, point.y, point.z, SoundEvents.IRON_TRAPDOOR_CLOSE,
                SoundSource.PLAYERS, .54F * volume, this == WHIP || this == CLAWS ? 1.36F : .73F);
        return true;
    }
}
