package com.codex.blacklight.combat;

import com.codex.blacklight.firearms.FirearmsCombat;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Optional nonliving hulls. An opt-in type tag is deliberately narrower than
 * isVehicle(), which includes mounts, riders, seats and carried mobs. */
public final class ExternalHull {
    private ExternalHull() {}
    private static final class Keys {
        private static final TagKey<EntityType<?>> OPT_IN = TagKey.create(Registries.ENTITY_TYPE,
                ResourceLocation.fromNamespaceAndPath("blacklight", "weapon_vehicles"));
        private static final ResourceKey<DamageType> STRIKE = ResourceKey.create(Registries.DAMAGE_TYPE,
                ResourceLocation.fromNamespaceAndPath("blacklight", "biomass_strike"));
    }
    private enum Kind { UNKNOWN, SUPERB, AIRCRAFT, SHIP }
    private static final ClassValue<Kind> KIND = new ClassValue<>() {
        @Override protected Kind computeValue(Class<?> type) {
            for (var c = type; c != null; c = c.getSuperclass()) {
                switch (c.getName()) {
                    case "com.atsuishio.superbwarfare.entity.vehicle.VehicleAssemblingTableVehicleEntity":
                        return Kind.UNKNOWN;
                    case "com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity":
                        return Kind.SUPERB;
                    case "com.talhanation.smallships.world.entity.ship.Ship":
                        return Kind.SHIP;
                    case "immersive_aircraft.entity.VehicleEntity":
                        return Kind.AIRCRAFT;
                }
            }
            return Kind.UNKNOWN;
        }
    };

    public static boolean timber(Entity subject) {
        return subject != null && KIND.get(subject.getClass()) == Kind.SHIP;
    }

    /** Compact aircraft and thin planks cannot hold a tank-sized fold. */
    public static double skinDepth(Entity hull) {
        return switch (KIND.get(hull.getClass())) {
            case AIRCRAFT -> .265;
            case SHIP -> .34;
            default -> .6;
        };
    }

    public static boolean matches(Entity subject) {
        return subject != null && !(subject instanceof LivingEntity || subject instanceof Projectile)
                && (KIND.get(subject.getClass()) != Kind.UNKNOWN || subject.getType().is(Keys.OPT_IN));
    }

    public static boolean selectable(Player player, Entity hull) {
        if (!matches(hull) || player.level() != hull.level() || hull.isRemoved() || !hull.isAlive()
                || hull.isInvulnerable() || hull.isInvisibleTo(player) || hull.isSpectator()
                || hull.getRootVehicle() == player.getRootVehicle() || player.isAlliedTo(hull)) return false;
        for (var rider : hull.getIndirectPassengers()) {
            if (!(rider instanceof LivingEntity living)) continue;
            if (FirearmsCombat.protectedTarget(player, living)) return false;
            if (living instanceof Player other && (other.isCreative() || other.isSpectator()
                    || !player.canHarmPlayer(other)
                    || hull.level() instanceof ServerLevel level && !level.getServer().isPvpAllowed())) return false;
        }
        return true;
    }

    // The optional API is looked up once per class. Never cache a vehicle or
    // yesterday's pose. A rotating turret can change without the chassis moving.
    private static final ClassValue<java.util.Optional<Method>> PARTS = reader("getOBBs");
    private static final ClassValue<java.util.Optional<Method>> SHAPES = reader("getShapes");
    private static final ClassValue<java.util.Optional<Method>> HEALTH = reader("getHealth");

    private static ClassValue<java.util.Optional<Method>> reader(String name) {
        return new ClassValue<>() {
            @Override protected java.util.Optional<Method> computeValue(Class<?> type) {
                try {
                    return java.util.Optional.of(type.getMethod(name));
                } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
                    return java.util.Optional.empty();
                }
            }
        };
    }

    private static double health(Entity hull) {
        Method getter = HEALTH.get(hull.getClass()).orElse(null);
        try {
            if (getter != null && getter.invoke(hull) instanceof Number hp) return hp.doubleValue();
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // A version without the accessor uses its hurt result.
        }
        return Double.NaN;
    }

    static boolean hurt(ServerPlayer owner, Entity hull, DamageSource melee, float damage, float mechanical) {
        if (KIND.get(hull.getClass()) != Kind.SUPERB) return hull.hurt(melee, damage);
        // SBW's tanks explicitly ignore hand punches. Blacklight attacks are a
        // separate player-owned damage type in chassis units. It is not tagged
        // as bypassing armour: SBW still applies its plate, angle and team rules.
        var holder = owner.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolder(Keys.STRIKE);
        if (holder.isEmpty()) return hull.hurt(melee, damage);
        var source = new DamageSource(holder.get(), owner);
        if (hull.isInvulnerableTo(source)) return false;
        return apply(hull, source, mechanical);
    }

    static boolean apply(Entity hull, DamageSource source, float damage) {
        if (KIND.get(hull.getClass()) != Kind.SUPERB) return hull.hurt(source, damage);
        double before = health(hull);
        boolean accepted = hull.hurt(source, damage);
        // 0.8.9.2 delegates the return value to Entity.hurt even when onHurt
        // already spent durability. Never retry or assign health ourselves.
        return accepted || (Double.isFinite(before) && health(hull) < before);
    }

    private record Access(Field center, Method half, Method rotation) {}
    private static final ClassValue<java.util.Optional<Access>> SHAPE = new ClassValue<>() {
        @Override protected java.util.Optional<Access> computeValue(Class<?> type) {
            try {
                return java.util.Optional.of(new Access(type.getField("center"),
                        type.getMethod("extents"), type.getMethod("rotation")));
            } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
                return java.util.Optional.empty();
            }
        }
    };

    private static Vec3 vector(Vector3d v) {
        return new Vec3(v.x, v.y, v.z);
    }

    static HydraContact.Box oriented(Vec3 origin, Vector3d center, Vector3d half, Quaterniond rotation) {
        if (center == null || half == null || rotation == null || !center.isFinite() || !half.isFinite()
                || !rotation.isFinite() || rotation.lengthSquared() < 1e-8
                || Math.min(half.x, Math.min(half.y, half.z)) <= 0
                || Math.max(half.x, Math.max(half.y, half.z)) > 64) return null;
        var at = vector(center);
        if (origin.distanceToSqr(at) > 96 * 96) return null;
        var q = new Quaterniond(rotation).normalize();
        return HydraContact.oriented(at, vector(half), vector(q.transform(new Vector3d(1, 0, 0))),
                vector(q.transform(new Vector3d(0, 1, 0))), vector(q.transform(new Vector3d(0, 0, 1))));
    }

    static List<HydraContact.Box> boxes(Entity hull) {
        if (KIND.get(hull.getClass()) == Kind.SUPERB) {
            var reader = PARTS.get(hull.getClass()).orElse(null);
            try {
                if (reader != null && reader.invoke(hull) instanceof List<?> parts) {
                    var result = new ArrayList<HydraContact.Box>(Math.min(parts.size(), 48));
                    for (int i = 0; i < Math.min(48, parts.size()); i++) {
                        var part = parts.get(i);
                        if (part == null) continue;
                        var fields = SHAPE.get(part.getClass()).orElse(null);
                        if (fields == null) break;
                        var box = oriented(hull.position(), (Vector3d) fields.center.get(part),
                                (Vector3d) fields.half.invoke(part), (Quaterniond) fields.rotation.invoke(part));
                        if (box != null) result.add(box);
                    }
                    if (!result.isEmpty()) return result;
                }
            } catch (ReflectiveOperationException | ClassCastException | LinkageError unavailable) {
                // A different mod version may only expose its regular collision volume.
            }
        }
        if (KIND.get(hull.getClass()) == Kind.AIRCRAFT) {
            // getShapes() includes the fuselage as well as transformed wing
            // and tail boxes. The union AABB would fill the air between them.
            var reader = SHAPES.get(hull.getClass()).orElse(null);
            try {
                if (reader != null && reader.invoke(hull) instanceof List<?> parts) {
                    var result = new ArrayList<HydraContact.Box>(Math.min(48, parts.size()));
                    for (int i = 0; i < Math.min(48, parts.size()); i++) {
                        if (parts.get(i) instanceof AABB a && hull.distanceToSqr(a.getCenter()) < 96 * 96
                                && a.getXsize() > 0 && a.getYsize() > 0 && a.getZsize() > 0
                                && a.getSize() < 64) result.add(axisBox(a));
                    }
                    if (!result.isEmpty()) return result;
                }
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                // Older versions only expose the central hitbox.
            }
        }
        if (KIND.get(hull.getClass()) == Kind.SHIP) {
            var id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(hull.getType());
            if (id != null && id.getNamespace().equals("smallships"))
                return shipBoxes(hull.getBoundingBox(), id.getPath(), hull.getYRot());
        }
        return List.of(axisBox(hull.getBoundingBox()));
    }

    // Small Ships 2.0.0-b1.4 exposes one square boat hitbox, even for long
    // hulls. Approximate the planking at deck level. Exclude the bowsprit,
    // rigging and oars. Use the mod's own box if its dimensions change.
    static List<HydraContact.Box> shipBoxes(AABB body, String type, float yaw) {
        if (!Float.isFinite(yaw) || Math.abs(body.getXsize() - 3.5) > .01
                || Math.abs(body.getZsize() - 3.5) > .01 || Math.abs(body.getYsize() - 1.25) > .01)
            return List.of(axisBox(body));
        return switch (type) {
            case "cog" -> planks(body, yaw, 3.60, 3.18, 1.48, 1.65, 1.22, .58);
            case "brigg" -> planks(body, yaw, 4.13, 3.90, 1.81, 1.72, 1.29, .91);
            case "galley" -> planks(body, yaw, 4.26, 3.64, 1.48, 1.53, 1.21, 1.15);
            case "drakkar" -> planks(body, yaw, 3.59, 4.63, 1.46, 1.54, 1.16, 1.12);
            default -> List.of(axisBox(body));
        };
    }

    private static List<HydraContact.Box> planks(AABB body, float yaw, double aft, double fore,
            double halfBeam, double height, double sternBeam, double bowBeam) {
        var forward = Vec3.directionFromRotation(0, yaw).normalize();
        var right = new Vec3(forward.z, 0, -forward.x);
        var up = new Vec3(0, 1, 0);
        var center = new Vec3(body.getCenter().x, body.minY + height * .5, body.getCenter().z);
        return List.of(
                HydraContact.oriented(center.add(forward.scale((fore - aft) * .32)),
                        new Vec3(halfBeam, height * .5, (fore + aft) * .32), right, up, forward),
                HydraContact.oriented(center.add(forward.scale(-aft * .82)),
                        new Vec3(sternBeam, height * .5, aft * .18), right, up, forward),
                HydraContact.oriented(center.add(forward.scale(fore * .82)),
                        new Vec3(bowBeam, height * .5, fore * .18), right, up, forward));
    }

    static HydraContact.Box axisBox(AABB a) {
        return HydraContact.oriented(a.getCenter(), new Vec3(a.getXsize(), a.getYsize(), a.getZsize()).scale(.5),
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
    }

    static Vec3 closest(Entity hull, Vec3 eye) {
        Vec3 point = null;
        double minimum = Double.POSITIVE_INFINITY;
        for (var box : boxes(hull)) {
            var next = box.nearest(eye);
            double d = eye.distanceToSqr(next);
            if (d < minimum) { point = next; minimum = d; }
        }
        return point == null ? hull.getBoundingBox().getCenter() : point;
    }
}
