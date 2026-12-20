package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;

/** Secondary motion on the original three-contact clock. The two-tick
 * impact hold is shared by the actor, the target and the wound solver. */
final class BracedEffort {
    final float t, held, brace, load, drive, pull, resist, shock, wrench, counter, settle;
    final float leftStep, rightStep, transfer;

    BracedEffort(PowerForm form, float t, float struggle) {
        this.t = t;
        var stroke = HeavyConsume.stroke(form, t);
        held = 1 - stroke.release();
        brace = stroke.brace();
        load = stroke.wind();
        drive = stroke.drive();
        pull = stroke.pull();
        float hit = ConsumeSequence.contact(form, true);
        resist = struggle * (1 - ease(t, 0, .125f));
        // The hip starts the blow. Force then runs back up the forearm into
        // the shoulders. Keep pressure on the wound while turning the wrist.
        shock = pulse(t, hit, hit + .037f, hit + .105f);
        wrench = pulse(t, hit + .032f, .59f, .72f);
        counter = pulse(t, hit + .090f, .56f, .67f);
        settle = pulse(t, .714f, .773f, .865f);
        // Rear foot moves first. The lead foot stays down until it lands.
        rightStep = ease(t, .741f, .804f);
        leftStep = ease(t, .805f, .866f);
        transfer = pulse(t, .715f, .765f, .799f) - pulse(t, .795f, .832f, .866f);
    }

    static float ease(float t, float a, float b) {
        float u = Mth.clamp((t - a)/(b - a), 0, 1);
        return u*u*(3 - 2*u);
    }

    private static float pulse(float t, float a, float peak, float b) {
        return ease(t, a, peak)*(1 - ease(t, peak, b));
    }
}
