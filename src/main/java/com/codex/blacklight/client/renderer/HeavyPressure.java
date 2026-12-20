package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.HeavyConsumeMove;
import org.joml.Vector3f;

/** Finite travelling load on the attached body. A damped impulse transmits
 * momentum away from the contact while the support patch resists sliding. */
final class HeavyPressure {
    private final Vector3f center, travel, up, ground;
    private final float age, reach, amount, residual, bulge;
    private final float[] impulse;
    private final float fade;
    // Absolute-time responses shared by both passes and all vertices. Keep
    // expensive transcendental evaluations out of every skin and support pass.
    private static final int HZ = 32;
    private static final float[] NORMAL = curve(1.63F), HEAVY = curve(1.38F);
    private final boolean crush;

    HeavyPressure(HeavyConsumeMove move, HeavyContact.Strike hit, boolean second, float tick,
                  float span, Vector3f up, Vector3f forward, Vector3f right, Vector3f ground) {
        center = hit.point;
        this.up = up;
        this.ground = ground;
        age = tick - hit.time;
        // An inverted shell or a mirrored strip may present an inward-facing
        // triangle. Keep the direction consistent with the closing hand.
        var normal = new Vector3f(hit.inward);
        if (normal.dot(forward) < -.22F) normal.negate();
        float advance, rise, across;
        float depth, width, spread;
        switch (move) {
            case CRUSH -> {
                advance = second ? .29F : .54F; rise = second ? -1.26F : .84F; across = 0;
                depth = second ? .46F : .26F; width = .87F; spread = .54F;
            }
            case KNEE -> {
                advance = .67F; rise = second ? 1.03F : -.27F; across = .10F;
                depth = second ? .31F : .16F; width = .66F; spread = .33F;
            }
            case VAULT -> {
                advance = second ? -.62F : .27F; rise = second ? -.94F : -.48F; across = second ? -.61F : .28F;
                depth = second ? .34F : .23F; width = .78F; spread = .39F;
            }
            case PRESS -> {
                advance = .27F; rise = -.77F; across = second ? -.92F : .52F;
                depth = second ? .34F : .22F; width = .72F; spread = .42F;
            }
            case LASH, BIND, FLURRY -> {
                advance = second ? -1.18F : .33F; rise = second ? .21F : -.10F;
                across = move == HeavyConsumeMove.BIND ? 0 : second ? -.52F : .57F;
                depth = second ? .31F : .21F; width = .69F; spread = -.24F;
            }
            case RAKE, ORIGINAL -> {
                advance = .25F; rise = second ? -.27F : .31F; across = second ? -.56F : .56F;
                depth = second ? .26F : .18F; width = .57F; spread = .16F;
            }
            default -> throw new IllegalStateException();
        }
        var velocity = new Vector3f(hit.velocity);
        if (velocity.lengthSquared() > 1) velocity.normalize();
        var drive = new Vector3f(forward).mul(advance).fma(rise, up).fma(across, right)
                .fma(.18F, normal).fma(.49F, velocity);
        if (move == HeavyConsumeMove.RAKE || move == HeavyConsumeMove.ORIGINAL)
            drive.fma(.94F, hit.tangent);
        travel = HeavyContact.unit(drive, forward);
        crush = move == HeavyConsumeMove.CRUSH && second;
        float scale = Math.max(.76F, Math.min(1.26F, span / 2.85F));
        reach = Math.max(1.10F, Math.min(3.60F, span * width));
        amount = depth * scale * hit.force;
        residual = second ? (crush ? .52F : move == HeavyConsumeMove.PRESS ? .42F : .18F) : 0;
        bulge = spread;
        impulse = crush ? HEAVY : NORMAL;
        fade = second ? 1 - ease(41, 48, tick) : 1 - ease(7, 10, age);
    }

    static float ease(float a, float b, float x) {
        float f = Math.max(0,Math.min(1,(x-a)/(b-a)));
        return f*f*(3-2*f);
    }

    private static float[] curve(float rate) {
        float[] samples = new float[8 * HZ + 1];
        for (int i = 1; i < samples.length; i++) {
            float t = (float)i / HZ;
            samples[i] = (float)(Math.sin(t*rate)*Math.exp(-.49*t))*1.52F*(1-ease(6,8,t));
        }
        return samples;
    }

    private float pulse(float t) {
        if (t <= 0) return 0;
        if (t >= 8) return residual;
        float value = t * HZ;
        int i = (int)value;
        return residual * ease(.32F, 2.1F, t) + impulse[i] + (impulse[i+1]-impulse[i])*(value-i);
    }

    void apply(Vector3f p, Vector3f out) {
        if (fade <= 0 || age <= 0) return;
        float x = p.x-center.x, y = p.y-center.y, z = p.z-center.z;
        float d2 = (x*x+y*y+z*z)/(reach*reach);
        if (d2 >= 1) return;
        float d = (float)Math.sqrt(d2);
        float delay = d * (crush ? 2.8F : 2.05F);
        float load = pulse(age-delay);
        if (load == 0) return;
        float groundWeight = ease(.025F, .51F, p.dot(up) - ground.dot(up));
        float falloff = (1-d2)*(1-d2);
        float weight = amount * fade * falloff * groundWeight;
        if (weight == 0) return;
        float parallel = x * travel.x + y * travel.y + z * travel.z;
        // Flatten along the force and expel material sideways in a later ring.
        float expand = weight * bulge * pulse(age-delay-.28F) / reach;
        out.add((x - parallel*travel.x)*expand, (y - parallel*travel.y)*expand,
                (z - parallel*travel.z)*expand);
        out.fma(weight * load * (1 - .38F * parallel / reach), travel);
    }
}
