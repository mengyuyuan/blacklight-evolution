package com.codex.blacklight.combat;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.function.BooleanSupplier;

/** A weapon can hit several hull parts. Permission, damage and feedback belong
 * to the chassis, once in the move's contact window. */
public enum HullImpact {
    FIST(.78F, 1.03F), CLAWS(.91F, 1.42F), HAMMER(1.38F, .62F), WHIP(.98F, 1.23F),
    MUSCLE(1.16F, .77F), BLADE(1.09F, 1.13F), TENDRILS(1.02F, .87F), BLAST(1.44F, .58F),
    // Append only. Saved dents use the name, contact receipts use the ordinal.
    THROWN_BODY(1.03F,.88F), THROWN_BLOCK(1.27F,.96F), SPIKE(1.20F,1.07F);

    private static final HullImpact[] IDS = values();
    private final float weight, pitch;

    HullImpact(float weight, float pitch) {
        this.weight = weight;
        this.pitch = pitch;
    }

    public static HullImpact byId(int id) {
        return id >= 0 && id < IDS.length ? IDS[id] : FIST;
    }

    public static boolean validId(int id) { return id >= 0 && id < IDS.length; }

    public boolean thrown() { return this == THROWN_BODY || this == THROWN_BLOCK; }

    /** Presentation only. A fast glancing blow retains its scrape without making a deep dent. */
    float force(float damage, float charge, Vec3 travel, Vec3 normal) {
        double base = weight * (.84F + Math.min(.34F, damage / 72F) + Math.min(.32F, .32F * charge));
        if (thrown()) {
            double normalSpeed = Math.max(0, -travel.dot(normal));
            base *= .49 + .65 * Math.min(1, normalSpeed / 3.2);
        }
        return (float)Math.min(2.5, base);
    }

    static HullImpact forMove(PowerForm equipped, WeaponMove move) {
        // The common four-hit animation uses fists even when a blade/claws are equipped.
        return of(move.airCombo() || move==WeaponMove.AIR_GROUND_POUND
                ? WeaponMove.soundForm(equipped,move) : equipped);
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

    /** Shared aerial and unarmed clips can be played with a different equipped form. */
    public boolean matches(WeaponMove move) {
        if (move == null || thrown() || this == BLAST || this == SPIKE) return false;
        return move.shared() || this == of(move.form) || this == FIST && of(move.form) == MUSCLE;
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

    // Collision support is rounded to a fraction of a block and can sit
    // just above a rotor or armor plate. Test only the footprint, on the
    // tick that the engine reports support, then keep the ordinary ray,
    // permission and damage checks. Never enlarge the whole attack.
    static Vec3 footing(List<HydraContact.Box> skin,Vec3 feet,double radius) {
        var up=new Vec3(0,1,0);
        Vec3 hit=null;
        double best=Double.POSITIVE_INFINITY;
        for(var box:skin){
            Vec3 q=box.nearest(feet.add(0,.125,0));
            double gap=feet.y-q.y;
            if(gap< -1.e-5 || gap>.125 || q.subtract(feet).horizontalDistanceSqr()>radius*radius
                    || box.surfaceNormal(q,up).y<.60)continue;
            double d=q.distanceToSqr(feet);
            if(d<best){best=d;hit=q;}
        }
        return hit;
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
        return strike(player,hull,damage,point,skin,charge,first,current,Vec3.ZERO,false);
    }

    boolean strike(ServerPlayer player, Entity hull, float damage, Vec3 point, List<HydraContact.Box> skin,
                   float charge, boolean first, BooleanSupplier current, Vec3 travel, boolean finisher) {
        return resolve(player,hull,damage,point,skin,charge,first,current,travel,null,null,this == BLAST,finisher);
    }

    boolean thrown(ServerPlayer player, Entity hull, Entity projectile, float damage,
                   ProjectileSphereContact.Hit plate, Vec3 travel, float charge, BooleanSupplier current) {
        if (!thrown() || plate == null || projectile == null || travel == null
                || !Double.isFinite(travel.lengthSqr()) || travel.lengthSqr() < 1.e-10
                || !Float.isFinite(charge) || Math.abs(plate.normal().lengthSqr()-1) > .001) return false;
        return resolve(player,hull,damage,plate.point(),List.of(),Math.max(0,Math.min(1,charge)),
                true,current,travel,projectile,plate,false,false);
    }

    boolean spike(ServerPlayer player, Entity hull, float damage, Vec3 point, List<HydraContact.Box> skin,
                  float charge, boolean first, BooleanSupplier current, boolean scaled) {
        return resolve(player,hull,damage,point,skin,charge,first,current,new Vec3(0,1,0),null,null,scaled,false);
    }

    private boolean resolve(ServerPlayer player, Entity hull, float damage, Vec3 point,
                            List<HydraContact.Box> skin, float charge, boolean first, BooleanSupplier current,
                            Vec3 travel, Entity projectile, ProjectileSphereContact.Hit plate, boolean scaled, boolean finisher) {
        var level = player.serverLevel();
        // A thrown object has already swept terrain along its arc. Test the last contact
        // from the stopped cargo, not along a fresh straight line from the thrower's eyes.
        Vec3 origin = plate == null ? player.getEyePosition() : plate.center();
        if (point == null || !Double.isFinite(point.lengthSqr()) || !Float.isFinite(damage) || damage <= 0
                || !current.getAsBoolean() || !ExplicitTarget.mechanical(hull)
                || !VehicleDamageBridge.valid(player, level) || player.isSpectator()
                || !ExplicitTarget.selectable(player, hull) || !level.mayInteract(player, hull.blockPosition())
                || !VehicleDamageBridge.loaded(level, origin, point)
                || !CombatTargeting.clearRay(player, origin, point)) return false;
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
                || !VehicleDamageBridge.loaded(level, origin, point)
                || !CombatTargeting.clearRay(player, origin, point)) return false;
        if (plate == null) {
            if (this == SPIKE) origin = point.add(0,-16,0);
            point = surface(skin, point, origin);
        }
        Vec3 n = plate == null ? normal(skin, point, origin) : plate.normal();
        Vec3 incoming = projectile != null || this == SPIKE ? travel : point.subtract(origin);
        var source = projectile == null ? player.damageSources().playerAttack(player)
                : player.damageSources().thrown(projectile,player);
        float amount = scaled ? damage : damage * VehicleDamageBridge.prototypeScale(player);
        float impulse = force(damage, charge, travel, n);
        if(finisher)impulse=Math.min(2.3F,impulse*1.28F+.32F);
        // The existing cosmetic token also identifies the striker to observers.
        // Restrict retargeting to the actor who actually received this contact.
        long token = PlateImpact.token(player.getId(),level.random.nextInt(),travel,n);
        var strike = new PlateImpact(this, token, impulse);
        boolean accepted;
        if (hull instanceof MilitaryVehicle v) {
            float armor = scaled ? 1F : VehicleDamageBridge.meleeMultiplier(v);
            accepted = v.hurtAt(source, amount * armor, point, incoming,
                    VehicleFeedbackMotion.Impact.WEAPON, strike);
        } else if (hull instanceof BlackwatchHelicopter craft) {
            accepted = craft.hurtAt(source, amount, point, strike, incoming);
        } else {
            accepted = ExternalHull.hurt(player, hull, source, damage, amount);
        }
        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug(
                "Hull contact tool={} hull={} id={} accepted={} point={} normal={} force={}",
                this,hull.getType().getDescriptionId(),hull.getId(),accepted,point,n,impulse);
        if (!accepted) return false;
        float size = strike.force();
        var event = new GunplayFeedbackPayload(hull.getId(), ordinal(), GunplayFeedbackPayload.HULL_STRIKE, 3,
                point.x, point.y, point.z, chassis.x, chassis.y, chassis.z, (float)n.x, (float)n.y, (float)n.z,
                size, strike.token());
        if (event.valid()) PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, 80, event);
        ContactAudio.hull(player,hull,this,point,n,travel,size,first,this.pitch,ExternalHull.timber(hull),finisher);
        if (thrown()) {
            // This may arrive during the next (unrelated) hand strike.
            var effect = this == THROWN_BODY ? com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HULL_BODY
                    : com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HULL_BLOCK;
            SkillImpact.pulse(player,point,effect,Math.min(1.18F,size*.78F));
        }
        return true;
    }
}
