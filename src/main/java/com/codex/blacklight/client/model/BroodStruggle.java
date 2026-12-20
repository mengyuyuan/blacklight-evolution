package com.codex.blacklight.client.model;

import com.codex.blacklight.client.animation.HeavyReceiverMotion;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** Offsets for one render only. The gait keeps ownership of the actual ground samples. */
final class BroodStruggle {
    private BroodStruggle() {}

    /** A tripod carries the shell while the opposite feet kick. The second
     * contact swaps the loaded side. Don't sweep a raised toe through the actor. */
    static float foot(HeavyReceiverMotion motion, int i, float side, float back, Vector3f toe) {
        var leg = BroodLeg.LEGS[i];
        float radius = Mth.sqrt(leg.x*leg.x + leg.z*leg.z);
        float nx = leg.x/radius, nz = leg.z/radius;
        float near = nx*side + nz*back;
        float cross = nx*back - nz*side;
        float brace = BroodGait.tripod(i) == 0 ? 1 : -1;
        float step = Math.max(0, brace*motion.step());
        float free = step * (.82F + .18F*near);
        float fold = motion.gather();
        float swing = Mth.clamp(6.8F*free*motion.turn() + 2.2F*step*motion.trail(), -7, 7);
        float height = free*(10.8F + 1.8F*cross) + 5.1F*fold;
        float spread = free*(2.2F*motion.spread() - 1.8F*motion.rise()) - 8.2F*fold;
        // Leave space for a side-on grip even when the shell drops over it.
        if (near > .7F) spread += 3.1F*free;
        toe.add(nx*spread + nz*swing, height, nz*spread - nx*swing);
        float sign = (leg.x > 0 ? 1 : -1) * (leg.z > 0 ? 1 : -1);
        return sign * (.50F*free + .20F*fold) * (1 - BroodMotion.ease(near, .70F, 1));
    }
}
