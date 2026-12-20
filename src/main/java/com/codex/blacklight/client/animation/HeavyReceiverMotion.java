package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.combat.HunterConsume;
import net.minecraft.util.Mth;

import static com.codex.blacklight.client.animation.HeavyAction.ease;

/**
 * Art direction for the receiving half of a grounded grapple. The input clock is
 * shared with the attacker. Positive rise means up, drive means away from the
 * grip and fold means down towards it. Each rig converts these to its own axes.
 * No previous frame or client-side timer is needed when playback starts late.
 */
public record HeavyReceiverMotion(float rise, float drive, float fold, float turn, float bank,
                                  float reach, float spread, float step, float look, float trail,
                                  float gasp, float collapse, float gather) {
    private static float pulse(float t, float start, float peak, float end) {
        return ease(t, start, peak) * (1 - ease(t, peak, end));
    }

    public static HeavyReceiverMotion sample(ConsumeVisual scene, long now, float partial) {
        return sample(scene.heavyMove(), 20 * HunterConsume.seconds(scene, now, partial));
    }

    public static HeavyReceiverMotion sample(HeavyConsumeMove move, float tick) {
        float t = Mth.clamp(tick, 0, HunterConsume.COMPLETE_TICKS);
        var track = LocalConsumeTracks.get(move);
        if (track != null) return track.receiver(t);
        float load = pulse(t, 0, 7, 13.4F);
        // The hit is registered before the weight moves. The first recoil
        // must have cleared the strike path by the second contact.
        float a = pulse(t, 13.35F, 16.55F, 23.6F);
        float b = pulse(t, 30, 32.75F, 38.8F);
        float brace = pulse(t, 18, 23.8F, 30);
        float wind = pulse(t, 13.65F, 19, 28.6F);
        float follow = pulse(t, 31, 35, 42.5F);
        float chin = pulse(t, 14.25F, 18.1F, 25.6F);
        float snap = pulse(t, 30.95F, 34.3F, 41);
        float resist = pulse(t, 1, 8.4F, 15.7F);
        float draw = pulse(t, 34, 40.5F, 49);
        float fall = ease(t, 34, 44);
        float gather = ease(t, 38, 48);
        float rise, drive, fold, turn, bank, reach, spread, step, look, trail;
        switch (move) {
            case CRUSH -> {
                // A rising blow rocks the chest open. The forelimbs hang
                // for a moment, then both shoulders buckle under the slam.
                float hang = pulse(t, 16, 21.4F, 29.3F);
                float rebound = pulse(t, 33, 34.9F, 37.8F);
                rise = -.30F*load + a + .38F*hang - 1.13F*b - .36F*follow + .34F*rebound;
                drive = .15F*load + .79F*a + .26F*hang + .29F*b;
                fold = .31F*load - .88F*a - .38F*hang + .83F*b - .23F*rebound;
                turn = -.29F*load + .47F*a - .20F*hang - .24F*follow;
                bank = .23F*load - .44F*a + .18F*hang + .20F*b;
                reach = .78F*resist - .45F*wind + .36F*brace + .87F*follow;
                spread = .80F*wind + .15F*brace + .86F*b - .26F*follow;
                step = -.91F*wind + .67F*follow;
                look = -.86F*chin + .87F*snap - .23F*rebound;
                trail = -.76F*wind + .95F*follow;
            }
            case RAKE -> {
                // Defend one shoulder, recoil across the opposite diagonal,
                // then lose both guards as the claws part.
                rise = -.14F*load + .45F*a - .36F*brace - .61F*b + .20F*follow;
                drive = .42F*a - .21F*brace + .43F*b;
                fold = .20F*load - .33F*a + .38F*brace + .45F*b - .41F*follow;
                turn = .36F*load - .94F*a - .29F*wind + .25F*brace + .91F*b + .31F*follow;
                bank = -.22F*load + .89F*a + .30F*wind - .96F*b;
                reach = .86F*resist - .37F*a + .93F*brace - .46F*follow;
                spread = -.40F*load + .70F*wind - .35F*brace + 1.14F*follow;
                step = .88F*wind - .98F*follow;
                look = -.51F*chin + .56F*snap;
                trail = -.94F*chin + .98F*snap;
            }
            case LASH -> {
                // Cable catches. The far side resists, the body turns
                // through the pull and the head is last to change direction.
                float taut = pulse(t, 17, 24, 30.2F);
                float whip = pulse(t, 30, 34, 40.6F);
                rise = .22F*load - .43F*a + .51F*taut + .48F*b - .77F*follow;
                drive = .28F*load + .47F*a - .77F*taut - .95F*whip;
                fold = -.16F*load - .31F*a + .67F*taut + .56F*whip;
                turn = -.33F*load + .74F*a + .53F*taut - 1.13F*whip;
                bank = .22F*load - .55F*a - .69F*taut + .96F*whip;
                reach = .51F*resist + .80F*taut - .28F*b + .54F*follow;
                spread = .18F*load + .66F*wind - .30F*taut + .95F*whip;
                step = -.50F*a - .68F*taut + 1.04F*whip;
                look = -.62F*chin + .62F*snap;
                trail = .87F*chin - 1.05F*snap;
            }
            case VAULT -> {
                // Load the near end as the actor vaults. The far feet
                // scramble to catch the weight before the diagonal kick.
                float ride = pulse(t, 13.4F, 21.8F, 29.9F);
                rise = .17F*load - .68F*ride + .34F*b - .53F*follow;
                drive = -.17F*load + .42F*ride + .70F*b;
                fold = -.14F*load + .83F*ride - .56F*b + .38F*follow;
                turn = .36F*load - .72F*ride + .54F*b + .48F*follow;
                bank = -.31F*load + .67F*ride - .88F*b;
                reach = .56F*resist + .67F*ride - .51F*b + .78F*follow;
                spread = .24F*load + .47F*ride + .93F*b;
                step = .84F*ride - .92F*follow;
                look = .58F*chin - .78F*snap;
                trail = .69F*wind - .81F*snap;
            }
            case KNEE -> {
                // Body folds under the hands, fights back into the rising
                // knee, then goes slack across the performer's arms.
                rise = .21F*load - .76F*a - .27F*wind + .81F*b - .34F*follow;
                drive = .24F*load - .40F*a - .36F*brace + .72F*b;
                fold = -.29F*load + .83F*a + .43F*brace - .81F*b + .54F*follow;
                turn = .31F*load - .40F*a - .22F*brace + .77F*follow;
                bank = -.22F*load + .35F*wind - .58F*b + .28F*follow;
                reach = .73F*resist + .42F*a + .83F*brace - .63F*follow;
                spread = -.24F*load + .53F*wind + .95F*b;
                step = .71F*wind - .98F*follow;
                look = .77F*chin - .92F*snap;
                trail = .66F*wind - .70F*follow;
            }
            case PRESS -> {
                // Throw the free limb out for balance, then let the
                // shoulder that was carrying the load give way first.
                float tip = pulse(t, 2, 8.45F, 13.7F);
                rise = .24F*tip - .63F*a + .23F*brace - .78F*b;
                drive = .32F*tip + .47F*a + .18F*brace - .63F*follow;
                fold = -.33F*tip + .38F*a - .24F*brace + .72F*follow;
                turn = .42F*tip - .73F*a - .32F*brace + .97F*follow;
                bank = -.57F*tip + 1.04F*a + .28F*wind - .92F*b - .29F*follow;
                reach = .64F*resist + .52F*wind - .22F*b + .94F*follow;
                spread = .53F*tip + .78F*a - .24F*brace + .67F*follow;
                step = -.55F*tip + .95F*wind - .96F*follow;
                look = .50F*chin + .67F*snap;
                trail = .92F*chin - .90F*snap;
            }
            case BIND -> {
                // Shoulders fight outwards before the crossed lines
                // close. The far arm goes limp one beat after the near arm.
                float pinch = pulse(t, 13.6F, 22, 30.35F);
                float roll = pulse(t, 31, 36.8F, 43.2F);
                rise = .18F*load + .36F*a - .40F*pinch - .56F*b + .32F*roll;
                drive = .23F*load + .33F*a - .34F*pinch - .46F*roll;
                fold = -.22F*load - .53F*a + .56F*pinch + .79F*b;
                turn = .28F*load - .70F*pinch + .75F*b - .66F*roll;
                bank = -.23F*load + .62F*pinch - .89F*roll;
                reach = .75F*resist + 1.07F*pinch + .61F*b - .24F*roll;
                spread = .46F*load + .83F*a - .95F*pinch + .69F*roll;
                step = .78F*pinch - .99F*roll;
                look = -.42F*chin + .82F*snap;
                trail = -.68F*wind + .87F*follow;
            }
            case FLURRY -> {
                float f = move.frame(Math.max(0, t - .72F));
                float tug = pulse(f, 81, 92, 109) - pulse(f, 92, 109, 124)
                        + pulse(f, 109, 124, 134) - pulse(f, 124, 134, 142)
                        + pulse(f, 134, 142, 149) - pulse(f, 142, 149, 163);
                float tension = pulse(t, 14, 26, 38);
                rise = -.28F*load + .68F*a - .39F*tension - .41F*b + .32F*draw;
                drive = .21F*load + .48F*a - .40F*tension - .24F*Math.abs(tug);
                fold = .29F*load - .63F*a + .48F*tension + .34F*Math.abs(tug);
                turn = -.30F*load + .48F*a + .64F*tug;
                bank = .18F*load - .61F*a - .62F*tug;
                reach = .73F*resist + .85F*tension;
                spread = .81F*wind - .26F*tension + .55F*follow;
                step = -.78F*wind + .78F*follow;
                look = -.72F*chin + .48F*snap;
                trail = .52F*wind - .63F*tug;
            }
            default -> {
                // The original frontal blade pair retains its own actor clip.
                rise = -.19F*load + .54F*a - .26F*brace - .58F*b;
                drive = -.12F*load + .45F*a - .21F*brace + .39F*b;
                fold = .27F*load - .49F*a + .37F*brace + .64F*follow;
                turn = .19F*load - .63F*a + .66F*follow;
                bank = .46F*wind - .56F*follow;
                reach = .71F*resist + .78F*brace + .47F*b;
                spread = .56F*wind + .73F*follow;
                step = .76F*wind - .71F*follow;
                look = -.62F*chin + .57F*snap;
                trail = -.54F*wind + .76F*follow;
            }
        }
        float gasp = .19F*resist + .72F*chin + .88F*snap + .22F*draw;
        return new HeavyReceiverMotion(rise - .46F*fall, drive - .77F*draw, fold + .59F*fall,
                turn, bank, reach + .46F*draw, spread - .16F*fall, step, look + .52F*fall,
                trail, gasp, fall, gather);
    }
}
