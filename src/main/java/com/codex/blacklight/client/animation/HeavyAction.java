package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.HeavyConsumeMove;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * Original block-rig poses. Hand targets are offsets from the shell, feet
 * are in stance space. The hips may leave the floor during a vault, but the
 * server collision box never rides the receiver.
 */
final class HeavyAction {
    final Vector3f left = new Vector3f(-.23F, .05F, 0);
    final Vector3f right = new Vector3f(.23F, -.04F, 0);
    final Vector3f footL = new Vector3f(-.21F, 0, -.18F);
    final Vector3f footR = new Vector3f(.21F, 0, .18F);
    float shift, rise = -.13F, back, lean = .23F, twist = .08F, bank;
    private final float f;

    HeavyAction(HeavyConsumeMove move, float tick) {
        f = move.frame(tick);
        switch (move) {
            case VAULT -> vault();
            case KNEE -> knee();
            case PRESS -> press();
            case RAKE -> rake();
            case CRUSH -> crush();
            case LASH -> lash();
            case BIND -> bind();
            case FLURRY -> flurry();
            default -> { }
        }
    }

    static float ease(float t, float start, float end) {
        float x = Mth.clamp((t - start) / (end - start), 0F, 1F);
        return x*x*(3 - 2*x);
    }

    private float hold(float a, float b, float c, float d) {
        return ease(f, a, b) * (1 - ease(f, c, d));
    }

    private float hit(float a, float b, float c) { return hold(a, b, b, c); }

    // Two-hand catch, knees fold underneath, one high step, then push clear.
    private void vault() {
        float crouch = hit(0, 4, 8), catchGrip = hit(4, 8, 16);
        float hop = hold(8, 21, 25, 38), step = hit(18, 33, 46);
        float strike = hit(28, 38, 50), wind = hit(40, 56, 71);
        float tear = hit(59, 72, 81), kick = hit(72, 81, 91), land = hit(87, 92, 102);
        rise += -.16F*crouch + .50F*hop + .14F*step - .06F*strike + .31F*kick - .17F*land;
        shift += -.17F*hop + .13F*strike + .20F*kick;
        back += -.05F*catchGrip + .14F*wind + .14F*kick;
        lean += .32F*catchGrip + .42F*hop - .40F*wind + .36F*tear - .67F*kick + .28F*land;
        twist += -.55F*hop + .50F*strike - .76F*wind + .43F*tear + .66F*kick;
        bank += .33F*hop - .30F*strike - .44F*kick;
        footL.add(-.08F*step, .70F*hop + .44F*step + .42F*kick, -.29F*step + .18F*hop);
        footR.add(.18F*hop, .67F*hop + .60F*kick, .22F*hop + .23F*kick);
        left.add(-.09F*hop, .16F*hop - .18F*strike, 0);
        right.add(.26F*wind - .18F*tear, -.44F*wind + .39F*tear, .46F*wind);
    }

    // First fold the shoulders down. Keep both hands high as the left knee
    // drives up, then wrench across the body and force the receiver away.
    private void knee() {
        float tall = hit(0, 29, 55), drive = hit(34, 55, 69), brace = hit(51, 65, 81);
        float lift = hold(64, 88, 91, 105), cut = hit(86, 97, 116);
        float pull = hit(98, 119, 138), land = hit(120, 133, 159);
        rise += .095F*tall - .16F*drive + .17F*lift - .12F*cut - .09F*land;
        shift += .11F*lift - .13F*cut;
        lean += -.20F*tall + .52F*drive - .21F*brace - .45F*lift + .51F*cut - .37F*pull;
        twist += -.39F*tall + .24F*drive - .48F*lift + .76F*cut - .35F*pull;
        bank += -.15F*drive + .26F*lift - .26F*cut;
        back += .09F*brace - .078F*lift + .13F*pull;
        footL.add(.04F*lift, .78F*lift, -.34F*lift);
        footR.add(.035F*brace, .075F*brace, .12F*brace);
        left.add(-.08F*tall + .19F*cut, .34F*tall - .19F*drive + .13F*lift, .09F*tall);
        right.add(-.26F*cut + .19F*pull, .23F*tall - .18F*drive + .19F*lift - .24F*cut, .18F*pull);
    }

    // Lever from the left palm, swing the trailing leg round, land low on
    // the other side of the grip and drag diagonally toward the right hip.
    private void press() {
        float coil = hit(0, 19, 34), vault = hit(17, 39, 58), hook = hit(24, 45, 61);
        float fold = hit(43, 58, 68), reset = hit(58, 68, 80), drive = hit(70, 80, 87);
        float drag = hit(80, 89, 98), recoil = hit(89, 95, 118);
        rise += -.17F*coil + .46F*vault - .22F*fold + .05F*reset - .18F*drive - .12F*drag;
        shift += -.21F*vault + .18F*fold + .13F*drag;
        back += .11F*coil - .06F*drive + .17F*recoil;
        bank += -.72F*vault + .36F*fold - .14F*reset + .42F*drag;
        twist += -.63F*coil + .75F*vault - .58F*fold + .39F*drive - .88F*drag;
        lean += .61F*vault + .52F*fold - .26F*reset + .39F*drive - .42F*recoil;
        footL.add(-.15F*vault, .64F*vault, .19F*vault);
        footR.add(.38F*hook, .60F*vault + .44F*hook, -.35F*hook);
        right.add(.61F*vault - .24F*drive + .27F*drag, .64F*vault - .22F*fold - .34F*drag, .46F*vault + .23F*drag);
        left.add(.31F*drag, .13F*vault - .19F*fold - .28F*drag, .06F*drag);
    }

    // Offset the two swipes rather than mirroring a single claw stroke.
    private void rake() {
        float cock = hit(0, 8, 15), slash = hit(9, 15, 22), follow = hit(15, 19, 29);
        float other = hit(15, 23, 30), cross = hit(24, 30, 42), pass = hit(30, 40, 51);
        float high = hit(37, 53, 65), pierce = hit(55, 65, 70), split = hold(65, 70, 72, 86);
        rise += .09F*cock - .11F*slash + .09F*other - .14F*cross + .15F*high - .18F*pierce;
        shift += -.09F*slash + .105F*cross;
        twist += -.67F*cock + .54F*slash + .65F*other - .74F*cross - .27F*pass + .21F*split;
        lean += -.14F*cock + .33F*slash - .19F*other + .34F*cross - .32F*high + .41F*pierce - .55F*split;
        back += .12F*high + .13F*split;
        bank += -.17F*slash + .19F*cross;
        footR.add(.03F*other, .14F*other, -.28F*other);
        right.add(.57F*cock - .25F*slash - .43F*follow + .57F*split,
                .67F*cock - .36F*follow + .93F*high - .10F*pierce, .39F*cock + .24F*other + .27F*split);
        left.add(-.61F*other + .23F*cross + .43F*pass - .58F*split,
                .52F*other - .26F*pass + .79F*high, .38F*other + .16F*cock + .25F*split);
    }

    // Short rising blow, visible hang with both fists above the crown,
    // then drive through and rebound only a few centimetres on contact.
    private void crush() {
        float load = hit(0, 11, 20), upper = hit(12, 20, 29), plant = hit(21, 29, 40);
        float spring = hold(29, 42, 45, 58), high = hold(27, 43, 46, 59);
        float slam = hold(48, 59, 65, 89), bounce = hit(59, 61, 64), yank = hit(70, 93, 109);
        rise += -.18F*load + .13F*upper - .22F*plant + .49F*spring - .20F*slam + .055F*bounce;
        back += .09F*load + .11F*high - .05F*slam + .13F*yank;
        lean += .36F*load - .27F*upper + .27F*plant - .49F*high + .56F*slam - .11F*bounce - .39F*yank;
        twist += -.50F*load + .36F*upper - .20F*plant + .17F*yank;
        bank += -.16F*upper + .16F*spring;
        footL.add(.04F*spring, .83F*spring, .09F*spring);
        footR.add(.06F*spring, .58F*spring, .15F*spring);
        left.add(-.20F + .10F*slam, 1.32F*high - .12F*slam + .12F*bounce, .29F*high + .38F*yank);
        right.add(.19F - .11F*slam - .20F*upper, -.52F*load + .21F*upper + 1.44F*high - .10F*slam,
                .51F*load + .32F*high + .40F*yank);
    }

    private void lash() {
        float wind = hit(0, 22, 37), catchGrip = hit(24, 37, 45), turn = hit(37, 48, 60);
        float airborne = hit(35, 51, 63), throwAcross = hit(50, 60, 64), trail = hit(60, 64, 77);
        float land = hit(65, 80, 95);
        rise += -.12F*wind + .44F*airborne - .16F*land;
        shift += -.14F*wind + .16F*turn - .12F*throwAcross;
        back += .10F*wind + .12F*turn + .17F*trail;
        lean += -.17F*wind + .29F*catchGrip - .51F*turn + .32F*throwAcross - .38F*trail + .24F*land;
        twist += -.87F*wind + .52F*catchGrip - .91F*turn + .81F*throwAcross + .82F*trail;
        bank += -.32F*wind + .36F*airborne - .34F*trail;
        footL.add(-.18F*airborne, .51F*airborne, .47F*airborne);
        footR.add(.09F*airborne, .73F*airborne, -.43F*airborne);
        left.add(.18F*turn - .49F*trail, -.21F*wind + .16F*turn, .23F*trail);
        right.add(.78F*wind - .23F*catchGrip + .76F*turn - .28F*throwAcross - .62F*trail,
                .56F*wind + .70F*turn - .34F*trail, .55F*wind + .26F*turn + .20F*trail);
    }

    private void bind() {
        float open = hit(0, 14, 25), set = hit(16, 25, 32), spread = hit(26, 39, 50);
        float cinch = hit(39, 50, 60), wind = hit(51, 64, 71), drag = hit(63, 73, 80);
        float lift = hit(73, 80, 90), down = hit(83, 90, 112);
        rise += -.11F*set + .09F*spread - .15F*cinch + .14F*lift - .19F*down;
        lean += -.31F*open + .27F*set - .45F*spread + .37F*cinch - .35F*wind + .41F*drag - .24F*lift + .45F*down;
        shift += -.12F*spread + .12F*cinch;
        back += .10F*spread + .12F*wind;
        twist += .42F*open - .52F*spread + .39F*cinch - .67F*wind + .59F*drag;
        bank += .19F*spread - .17F*cinch + .29F*wind - .20F*drag;
        footL.add(-.06F*wind, .16F*wind, -.095F*wind);
        float width = .53F*open + .64F*spread - .13F*cinch;
        float arc = .24F*open + .28F*spread + .59F*lift - .41F*down;
        left.add(-width + .28F*drag, arc - .32F*spread + .32F*wind - .19F*drag, .30F*wind + .34F*spread);
        right.add(width - .16F*wind, arc + .23F*spread - .30F*wind + .20F*drag, .17F*drag + .36F*spread);
    }

    // Alternating pulls are visual beats inside a single continuous draw.
    private void flurry() {
        float open = hit(0, 32, 56), cast = hit(37, 56, 69), stretch = hit(56, 76, 92);
        float leftPull = hit(82, 92, 109) + hit(109, 124, 134) + hit(134, 142, 149);
        float rightPull = hit(92, 109, 124) + hit(124, 134, 142) + hit(142, 149, 162);
        float sweep = leftPull - rightPull, lift = hit(142, 169, 190);
        float close = hit(169, 190, 201), recoil = hit(190, 200, 224);
        rise += -.12F*cast + .10F*stretch + .32F*lift - .21F*close;
        lean += -.15F*open + .37F*cast - .41F*stretch + .11F*(leftPull + rightPull) - .33F*lift + .38F*close - .33F*recoil;
        twist += -.34F*open + .31F*cast - .48F*sweep + .31F*close;
        bank += .18F*sweep - .21F*lift;
        shift += .07F*sweep;
        back += .12F*stretch + .14F*recoil;
        footL.add(-.09F*lift, .46F*lift, .14F*lift);
        footR.add(.06F*lift, .39F*lift, -.07F*lift);
        float width = .37F*open + .55F*stretch + .29F*lift - .11F*close;
        left.add(-width - .36F*leftPull, .41F*open + .11F*sweep + .90F*lift - .17F*close,
                .25F*open + .36F*stretch + .36F*leftPull);
        right.add(width + .36F*rightPull, -.22F*open - .04F*sweep + .055F*leftPull + .87F*lift - .12F*close,
                .31F*open + .32F*stretch + .36F*rightPull - .115F*leftPull);
    }
}
