package com.codex.blacklight.client.model;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

import static com.codex.blacklight.client.model.BroodLeg.LEGS;

/**
 * One simulation per visible body. Feet stay in double precision world space
 * during support. Render interpolation and the inverse body rotation are
 * applied only after the two support samples have been interpolated.
 */
final class BroodGait {
    interface Floor {
        double height(double x, double y, double z);
    }

    private static final class Foot {
        double x, y, z, oldX, oldY, oldZ, startX, startY, startZ, endX, endY, endZ;
        float lift;

        void save() {
            oldX = x;
            oldY = y;
            oldZ = z;
        }

        void plant(double px, double py, double pz) {
            x = px;
            y = py;
            z = pz;
            save();
        }
    }

    private final Foot[] feet = new Foot[LEGS.length];
    private long tick = Long.MIN_VALUE;
    private double bx, by, bz;
    private float yaw, scale, velocityX, velocityZ, velocityYaw;
    private int group, age, duration;
    private boolean grounded;
    private float weight, bounce, sway, turn, air, landing, lean;
    private float oldWeight, oldBounce, oldSway, oldTurn, oldAir, oldLanding, oldLean;

    BroodGait() {
        for (int i = 0; i < feet.length; i++) feet[i] = new Foot();
    }

    static int tripod(int i) {
        // FL + MR + BL support FR + ML + BR and vice versa.
        return (i + i/2) & 1;
    }

    private static double homeX(int i, float yaw, float scale) {
        return scale * (-Mth.cos(yaw) * LEGS[i].x + Mth.sin(yaw) * LEGS[i].z) / 16;
    }

    private static double homeZ(int i, float yaw, float scale) {
        return scale * (-Mth.sin(yaw) * LEGS[i].x - Mth.cos(yaw) * LEGS[i].z) / 16;
    }

    private void remember() {
        oldWeight = weight;
        oldBounce = bounce;
        oldSway = sway;
        oldTurn = turn;
        oldAir = air;
        oldLanding = landing;
        oldLean = lean;
        for (Foot foot : feet) foot.save();
    }

    void tick(long now, double x, double y, double z, float degrees, float size,
              boolean onGround, Floor floor) {
        if (now == tick) return; // shadow pass, outlines, emissive and multiple frames
        // A renderer can skip a tick on a busy client. Advance the missing
        // intermediate poses so the support clock still runs at 20 Hz.
        if (tick != Long.MIN_VALUE && now > tick + 1 && now - tick <= 4
                && Math.hypot(x - bx, z - bz) < 2*size && Math.abs(y - by) < 1.5*size
                && Math.abs(Mth.wrapDegrees(degrees - yaw)) < 60) {
            while (tick + 1 < now) {
                float fraction = 1f / (now - tick);
                tick(tick + 1, Mth.lerp(fraction, bx, x), Mth.lerp(fraction, by, y),
                        Mth.lerp(fraction, bz, z), Mth.rotLerp(fraction, yaw, degrees), size, grounded, floor);
            }
        }
        double dx = x - bx, dz = z - bz;
        float dyaw = Mth.wrapDegrees(degrees - yaw);
        boolean reset = tick == Long.MIN_VALUE || now < tick || now - tick > 4
                || dx*dx + dz*dz > 4*size*size || Math.abs(y - by) > 2.5*size
                || Math.abs(dyaw) > 60 || Math.abs(size - scale) > .05f;
        float dt = reset ? 1 : now - tick;
        float fall = (float)(by - y);
        bx = x;
        by = y;
        bz = z;
        yaw = degrees;
        scale = size;
        tick = now;
        float angle = yaw * Mth.DEG_TO_RAD;

        if (reset) {
            grounded = onGround;
            air = grounded ? 0 : 1;
            group = age = duration = 0;
            velocityX = velocityZ = velocityYaw = 0;
            weight = sway = bounce = turn = landing = lean = 0;
            for (int i = 0; i < feet.length; i++) {
                double px = x + homeX(i, angle, size), pz = z + homeZ(i, angle, size);
                feet[i].plant(px, grounded ? ground(floor, px, pz) : y, pz);
            }
            remember();
            return;
        }

        remember();
        float vx = (float)dx/dt, vz = (float)dz/dt, spin = dyaw * Mth.DEG_TO_RAD / dt;
        float speed = (float)Math.sqrt(vx*vx + vz*vz) / size + Math.abs(spin)*1.8f;
        float accel = ((vz - velocityZ)*Mth.cos(angle) - (vx - velocityX)*Mth.sin(angle)) / size;
        velocityX = Mth.lerp(.68f, velocityX, vx);
        velocityZ = Mth.lerp(.68f, velocityZ, vz);
        velocityYaw = Mth.lerp(.58f, velocityYaw, spin);
        lean = Mth.lerp(.42f, lean, Mth.clamp(5*accel, -1, 1));
        turn = Mth.lerp(.4f, turn, Mth.clamp(6*spin, -1, 1));
        landing *= .58f;
        air = Mth.clamp(air + (onGround ? -.55f : .34f), 0, 1);

        if (!onGround || !grounded) {
            if (onGround) {
                landing = Math.min(1, .48f + Math.max(0, fall)/size);
            }
            grounded = onGround;
            age = duration = 0;
            weight *= .64f;
            bounce *= .55f;
            sway *= .55f;
            for (int i = 0; i < feet.length; i++) {
                Foot f = feet[i];
                double px = x + homeX(i, angle, size), pz = z + homeZ(i, angle, size);
                f.x = Mth.lerp(onGround ? 1 : .65, f.x, px);
                f.z = Mth.lerp(onGround ? 1 : .65, f.z, pz);
                f.y = onGround ? ground(floor, px, pz) : y;
            }
            return;
        }

        if (duration == 0) {
            double error0 = error(0, angle), error1 = error(1, angle);
            boolean moving = speed > .024f;
            if (moving || Math.max(error0, error1) > .085 * size) {
                if (!moving || Math.min(error0, error1) < .015*size) group = error0 >= error1 ? 0 : 1;
                begin(angle, speed, moving, floor);
            } else if (floor != null && now % 3 == 0) {
                // A block can be placed or mined under a stationary foot.
                Foot f = feet[(int)Math.floorMod(now / 3, (long)feet.length)];
                f.y = ground(floor, f.x, f.z);
            }
        }
        weight = Mth.lerp(.33f, weight, duration == 0 ? 0 : Mth.clamp(.26f + 2.7f*speed, .26f, 1));
        if (duration == 0) {
            bounce *= .55f;
            sway *= .6f;
            return;
        }

        // A turn can become a strafe before the next tripod lands. Correct
        // the prediction once at the apex, never drag the supporting feet.
        if (duration >= 3 && age == duration/2) {
            predict(angle, speed, speed > .024f, floor, true);
        }
        float t = ++age / (float)duration;
        float blend = t*t*(3 - 2*t);
        float arc = 4*t*(1-t);
        bounce = arc * weight;
        sway = (group == 0 ? 1 : -1) * bounce;
        for (int i = 0; i < feet.length; i++) {
            if (tripod(i) != group) continue;
            Foot f = feet[i];
            f.x = Mth.lerp(blend, f.startX, f.endX);
            f.z = Mth.lerp(blend, f.startZ, f.endZ);
            f.y = Mth.lerp(blend, f.startY, f.endY) + arc * f.lift;
        }
        if (age >= duration) {
            age = duration = 0;
            group ^= 1;
        }
    }

    private double ground(Floor floor, double x, double z) {
        if (floor == null) return by;
        return Mth.clamp(floor.height(x, by, z), by - scale, by + scale);
    }

    private double error(int set, float angle) {
        double max = 0;
        for (int i = 0; i < feet.length; i++) {
            if (tripod(i) != set) continue;
            double dx = feet[i].x - bx - homeX(i, angle, scale);
            double dz = feet[i].z - bz - homeZ(i, angle, scale);
            max = Math.max(max, dx*dx + dz*dz);
        }
        return Math.sqrt(max);
    }

    private void begin(float angle, float speed, boolean moving, Floor floor) {
        duration = moving ? Mth.clamp(Math.round(1 / (.105f + .76f*speed)), 2, 6) : 4;
        predict(angle, speed, moving, floor, false);
    }

    private void predict(float angle, float speed, boolean moving, Floor floor, boolean correcting) {
        // Predict the middle of the following support interval, with a
        // reach limit for sprint boosts and sudden mouse turns.
        float ahead = moving ? Math.min(duration*1.5f - 1 - age, .93f/speed) : 0;
        float landingYaw = angle + velocityYaw*ahead;
        for (int i = 0; i < feet.length; i++) {
            if (tripod(i) != group) continue;
            Foot f = feet[i];
            double x = bx + velocityX*ahead + homeX(i, landingYaw, scale);
            double z = bz + velocityZ*ahead + homeZ(i, landingYaw, scale);
            if (correcting) {
                double dx = x - f.endX, dz = z - f.endZ;
                double distance = dx*dx + dz*dz;
                if (distance < .026*scale*scale) continue;
                double mix = Math.min(.84, .69*scale/Math.sqrt(distance));
                f.endX += dx*mix;
                f.endZ += dz*mix;
                f.endY = ground(floor, f.endX, f.endZ);
                continue;
            }
            f.startX = f.x;
            f.startY = f.y;
            f.startZ = f.z;
            f.endX = x;
            f.endZ = z;
            f.endY = ground(floor, f.endX, f.endZ);
            double travel = Math.hypot(f.endX - f.x, f.endZ - f.z);
            f.lift = (float)Math.min(.46*scale, .075*scale + .19*travel + .32*Math.abs(f.endY - f.y));
        }
    }

    /** Convert the planted foot into the current interpolated render frame. */
    void target(int i, float p, double x, double y, double z, float cos, float sin, Vector3f out) {
        Foot f = feet[i];
        double dx = Mth.lerp(p, f.oldX, f.x) - x, dz = Mth.lerp(p, f.oldZ, f.z) - z;
        float tuck = air(p);
        float unit = 16 / scale;
        out.set((float)(-cos*dx - sin*dz)*unit * (1 - .19f*tuck),
                (float)(Mth.lerp(p, f.oldY, f.y) - y)*unit - .14f + tuck*(i < 2 ? 7 : 5),
                (float)(sin*dx - cos*dz)*unit * (1 - .14f*tuck));
    }

    float weight(float p)  { return Mth.lerp(p, oldWeight, weight); }
    float bounce(float p)  { return Mth.lerp(p, oldBounce, bounce); }
    float sway(float p)    { return Mth.lerp(p, oldSway, sway); }
    float lean(float p)    { return Mth.lerp(p, oldLean, lean); }
    float turn(float p)    { return Mth.lerp(p, oldTurn, turn); }
    float air(float p)     { return Mth.lerp(p, oldAir, air); }
    float landing(float p) { return Mth.lerp(p, oldLanding, landing); }
}
